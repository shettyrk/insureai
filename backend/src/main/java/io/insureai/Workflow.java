package io.insureai;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
class Workflow {
    final Core c;
    Workflow(Core c) {
        this.c=c;
    }
    record Rule(@NotBlank String from,@NotBlank String to,boolean enabled) {
    }
    record Config(@Min(1) @Max(720) int reviewHours,@Positive @Digits(integer=12,fraction=2) BigDecimal managerLimit,@NotNull @Size(max=40)List<@Valid Rule> transitions) {
    }
    @PutMapping("/workflow") @Transactional public Result update(@Valid @RequestBody Config cfg) {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        c.one("select id from tenants where id=? for update",a.tenant());
        c.db.update("delete from workflow_definitions where tenant_id=?",a.tenant());
        c.db.update("insert into workflow_definitions values(?,?,?)",a.tenant(),cfg.reviewHours(),cfg.managerLimit());
        c.db.update("delete from workflow_transitions where tenant_id=?",a.tenant());
        for (var r:cfg.transitions()) {
            Core.check(Cases.EDGES.getOrDefault(r.from(),List.of()).contains(r.to()),"Unknown transition");
            c.db.update("insert into workflow_transitions values(?,?,?,?)",a.tenant(),r.from(),r.to(),r.enabled());
        }
        c.audit(a.tenant(),"WORKFLOW_UPDATED","");
        return Result.ok(true);
    }
    Map<String,Object> config() {
        var rows=c.db.queryForList("select review_hours,manager_limit from workflow_definitions where tenant_id=?",c.actor().tenant());
        return rows.isEmpty()?Map.of("review_hours",48):rows.getFirst();
    }
    java.sql.Timestamp due() {
        return java.sql.Timestamp.from(Instant.now().plus(Duration.ofHours(((Number)config().get("review_hours")).longValue())));
    }
    void permit(String from,String to,BigDecimal amount) {
        long disabled=c.db.queryForObject("select count(*) from workflow_transitions where tenant_id=? and from_status=? and to_status=? and enabled=false",Long.class,c.actor().tenant(),from,to);
        Core.check(disabled==0,"Transition is disabled by workspace configuration");
        var limit=(BigDecimal)config().get("manager_limit");
        if (List.of("APPROVED","PARTIALLY_APPROVED").contains(to)&&limit!=null&&amount!=null)Core.check(amount.compareTo(limit)<=0,"Amount exceeds delegated manager limit");
    }
    @GetMapping("/workflow") Result read() {
        c.actor().require("TENANT_ADMIN","CLAIMS_MANAGER");
        return Result.ok(Map.of("definition",config(),"supported",Cases.EDGES,"overrides",c.db.queryForList("select from_status,to_status,enabled from workflow_transitions where tenant_id=?",c.actor().tenant())));
    }
    @GetMapping("/claims/overdue") Result overdue() {
        var a=c.actor();
        a.require("CLAIMS_MANAGER","TENANT_ADMIN");
        return Result.ok(c.db.queryForList("select id,status,due_at,assignee,escalated from claims where tenant_id=? and due_at<current_timestamp and status not in ('CLOSED','SETTLED','REJECTED') order by due_at",a.tenant()));
    }
    @PostMapping("/claims/{id}/escalate") @Transactional public Result escalate(@PathVariable UUID id,@Valid @RequestBody Catalog.Reason reason) {
        var a=c.actor();
        a.require("CLAIMS_MANAGER");
        Core.check(c.db.update("update claims set escalated=true where tenant_id=? and id=? and escalated=false and status not in ('CLOSED','SETTLED','REJECTED')",a.tenant(),id)==1,"Case unavailable for escalation");
        c.audit(id,"CLAIM_ESCALATED",reason.reason());
        for (var manager:c.db.queryForList("select id from users where tenant_id=? and role='CLAIMS_MANAGER' and active=true",UUID.class,a.tenant()))c.notify(id,manager,"Claim escalated");
        return Result.ok(id);
    }
}
