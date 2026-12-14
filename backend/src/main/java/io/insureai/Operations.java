package io.insureai;

import java.util.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
class Operations {
    final Core c;
    final io.insureai.notification.NotificationRepository inbox;
    Operations(Core c,io.insureai.notification.NotificationRepository inbox) {
        this.c=c;
        this.inbox=inbox;
    }
    @GetMapping("/dashboard") Result dashboard() {
        var a=c.actor();
        var m=new LinkedHashMap<String,Object>();
        if (a.is("SUPER_ADMIN","PLATFORM_SUPPORT")) {
            m.put("Workspaces",c.db.queryForObject("select count(*) from tenants where slug<>'platform'",Long.class));
            m.put("Active workspaces",c.db.queryForObject("select count(*) from tenants where active=true and slug<>'platform'",Long.class));
            return Result.ok(m);
        }
        if (a.is("INSPECTOR")) {
            m.put("Assigned inspections",count("select count(*) from inspections where tenant_id=? and assignee=? and status='ASSIGNED'",a.tenant(),a.id()));
            m.put("Completed inspections",count("select count(*) from inspections where tenant_id=? and assignee=? and status='COMPLETE'",a.tenant(),a.id()));
            return Result.ok(m);
        }
        if (a.customer()||a.is("TENANT_ADMIN","UNDERWRITER","FINANCE_OFFICER","INSURANCE_AGENT")) {
            String scope=a.customer()?" and owner_id=?":"";
            Object[] args=a.customer()?new Object[] {
                a.tenant(),a.id()
            }
            :new Object[] {
                a.tenant()
            };
            m.put("Active policies",count("select count(*) from policies where tenant_id=? and status in ('ACTIVE','LINKED') and current_date between effective_from and effective_until"+scope,args));
            if(!a.customer())m.put("Applications",count("select count(*) from policies where tenant_id=? and status in ('INSPECTION_PENDING','UNDER_REVIEW','AWAITING_PAYMENT')"+scope,args));
        }
        if (!a.is("INSURANCE_AGENT","UNDERWRITER")) {
            String scope=a.customer()?" and owner_id=?":a.is("CLAIMS_OFFICER","FRAUD_INVESTIGATOR")?" and assignee=?":"";
            Object[] args=scope.isEmpty()?new Object[] {
                a.tenant()
            }
            :new Object[] {
                a.tenant(),a.id()
            };
            m.put("Open claims",count("select count(*) from claims where tenant_id=? and status not in ('SETTLED','REJECTED','CLOSED')"+scope,args));
            m.put("Settled claims",count("select count(*) from claims where tenant_id=? and status='SETTLED'"+scope,args));
        }
        if (a.is("TENANT_ADMIN","FINANCE_OFFICER"))m.put("Premium collected (INR)",c.db.queryForObject("select coalesce(sum(amount),0) from policy_payments where tenant_id=?",java.math.BigDecimal.class,a.tenant()));
        if(a.is("TENANT_ADMIN")){
            m.put("Customers",count("select count(*) from users where tenant_id=? and role in ('CUSTOMER','CORPORATE_CUSTOMER')",a.tenant()));
            m.put("Total claims",count("select count(*) from claims where tenant_id=?",a.tenant()));
            m.put("Rejected claims",count("select count(distinct claim_id) from claim_history where tenant_id=? and to_status='REJECTED'",a.tenant()));
            m.put("Outstanding settlement (INR)",c.one("select coalesce(sum(approved_amount),0) as amount from claims where tenant_id=? and status in ('APPROVED','PARTIALLY_APPROVED','SETTLEMENT_PENDING')",a.tenant()).get("amount"));
            m.put("Inspection completion (%)",c.one("select coalesce(round(100.0*sum(case when status='COMPLETE' then 1 else 0 end)/nullif(count(*),0),1),0) as rate from inspections where tenant_id=?",a.tenant()).get("rate"));
            m.put("Average decision time (hours)",c.one("select coalesce(round(avg((extract(epoch from h.created_at)-extract(epoch from cl.created_at))/3600),2),0) as hours from claim_history h join claims cl on cl.id=h.claim_id and cl.tenant_id=h.tenant_id where h.tenant_id=? and h.to_status in ('APPROVED','PARTIALLY_APPROVED','REJECTED')",a.tenant()).get("hours"));
        }
        return Result.ok(m);
    }
    long count(String sql,Object...args) {
        return c.db.queryForObject(sql,Long.class,args);
    }
    @GetMapping("/notifications") Result notifications(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="200")int size) {
        Core.check(page>=0&&page<=100000&&size>0&&size<=200,"Invalid inbox page");
        var a=c.actor();
        var items=inbox.findByTenantIdAndRecipientOrderByCreatedAtDescIdDesc(a.tenant(),a.id(),org.springframework.data.domain.PageRequest.of(page,size));
        return Result.ok(items.stream().map(io.insureai.notification.NotificationEntry::view).toList());
    }
    @NeedsPermission("audit.read") @GetMapping("/audit") Result audit() {
        var a=c.actor();
        a.require("TENANT_ADMIN","SUPER_ADMIN");
        return Result.ok(c.db.queryForList("select id,actor,subject,action,created_at from audit_logs where tenant_id=? union all select id,cast(null as uuid),policy_id,event,created_at from provider_audit where tenant_id=? order by created_at desc limit 500",a.tenant(),a.tenant()));
    }
    @GetMapping("/payments") Result payments() {
        var a=c.actor();
        a.require("TENANT_ADMIN","FINANCE_OFFICER");
        return Result.ok(c.db.queryForList("select policy_id,amount,provider_ref,created_at from policy_payments where tenant_id=? order by created_at desc",a.tenant()));
    }
}
