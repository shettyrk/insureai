package io.insureai;

import java.time.*;
import java.util.*;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
@Service
class Maintenance {
    final Core c;
    final TransactionTemplate tx;
    Maintenance(Core c,TransactionTemplate tx) {
        this.c=c;
        this.tx=tx;
    }
    static void scope(Core c,UUID id) {
        if (c.db.getDataSource() instanceof DelegatingDataSource ds && ds.getTargetDataSource() instanceof HikariDataSource pool && pool.getJdbcUrl().startsWith("jdbc:postgresql:")) {
            c.db.queryForObject("select set_config('insureai.tenant',?,true)",String.class,id.toString());
        }
    }
    @Scheduled(fixedDelayString="${MAINTENANCE_INTERVAL_MS:3600000}") public void maintain() {
        c.db.update("delete from notification_tickets where expires_at<current_timestamp");
        c.db.update("delete from identity_challenges where expires_at<current_timestamp");
        c.db.update("update tenants set active=false,subscription='SUSPENDED' where active=true and slug<>'platform' and subscription_until<current_date");
        LocalDate today=LocalDate.now(ZoneOffset.UTC);
        for (UUID tenant:c.db.queryForList("select id from tenants where active=true and slug<>'platform'",UUID.class)) {
            tx.executeWithoutResult(status-> {
                scope(c,tenant);
                var rows=c.db.queryForList("select p.id,p.owner_id,p.effective_until from policies p where p.tenant_id=? and p.status='ACTIVE' and p.effective_until between ? and ? and not exists(select 1 from reminder_dispatch r where r.tenant_id=p.tenant_id and r.policy_id=p.id and r.reminder_date=p.effective_until) order by p.id limit 100 for update skip locked",tenant,today,today.plusDays(30));
                for (var row:rows) {
                    c.db.update("insert into reminder_dispatch values(?,?,?)",tenant,row.get("id"),row.get("effective_until"));
                    c.db.update("insert into notifications(id,tenant_id,recipient,subject,message) values(?,?,?,?,?)",UUID.randomUUID(),tenant,row.get("owner_id"),row.get("id"),"Policy expires on "+row.get("effective_until"));
                }
            });
            tx.executeWithoutResult(status->remindFilingDeadlines(tenant,today));
        }
    }
    /** Sends one reminder per insurer deadline that is due soon or already missed and still open. */
    void remindFilingDeadlines(UUID tenant,LocalDate today) {
        scope(c,tenant);
        var claims=c.db.queryForList("""
            select cl.id,cl.policy_id,cl.owner_id,cl.kind,cl.incident_date,cl.filing_acknowledgement,p.snapshot
            from claims cl join policies p on p.id=cl.policy_id and p.tenant_id=cl.tenant_id
            where cl.tenant_id=? and p.external_ref is not null and cl.status not in ('REJECTED','SETTLED','CLOSED')
              and cl.incident_date>=? order by cl.incident_date,cl.id limit 500
            """,tenant,today.minusDays(400));
        for (var claim:claims) {
            var snapshot=c.snapshot(claim);
            if (!snapshot.has("filingWindows"))continue;
            UUID id=(UUID)claim.get("id");
            var deadlines=FilingDeadlines.compute(snapshot,claim.get("kind").toString(),((java.sql.Date)claim.get("incident_date")).toLocalDate(),
                claim.get("filing_acknowledgement")!=null,Servicing.missing(c,tenant,id,(UUID)claim.get("policy_id")).isEmpty(),today);
            for (var d:deadlines) {
                if (d.status()==FilingDeadlines.Status.COMPLETE||d.daysRemaining()>FilingDeadlines.REMIND_DAYS_AHEAD)continue;
                boolean fresh=c.db.update("insert into claim_deadline_reminders(tenant_id,claim_id,step,due_on) select ?,?,?,? where not exists(select 1 from claim_deadline_reminders where tenant_id=? and claim_id=? and step=?)",
                    tenant,id,d.step().name(),d.dueOn(),tenant,id,d.step().name())==1;
                if (fresh)c.notifyFor(tenant,id,(UUID)claim.get("owner_id"),
                    d.label()+" by "+d.dueOn()+" ("+FilingDeadlines.describe(d.status(),d.daysRemaining())+").");
            }
        }
    }
}
