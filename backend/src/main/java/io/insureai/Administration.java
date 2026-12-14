package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
class Administration {
    final Core c;
    Administration(Core c) {
        this.c=c;
    }
    record Settings(@NotBlank @Size(max=120)String brandName,@NotNull @Pattern(regexp="#[0-9a-fA-F]{6}")String accent,boolean aiEnabled) {
    }
    @GetMapping("/settings") Result settings() {
        var a=c.actor();
        var rows=c.db.queryForList("select brand_name,accent,ai_enabled from tenant_settings where tenant_id=?",a.tenant());
        return Result.ok(rows.isEmpty()?Map.of("brand_name",c.one("select name from tenants where id=?",a.tenant()).get("name"),"accent","#195ba5","ai_enabled",false):rows.getFirst());
    }
    @PutMapping("/settings") @Transactional public Result settings(@Valid @RequestBody Settings p) {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        c.one("select id from tenants where id=? for update",a.tenant());
        c.db.update("delete from tenant_settings where tenant_id=?",a.tenant());
        c.db.update("insert into tenant_settings values(?,?,?,?)",a.tenant(),p.brandName(),p.accent(),p.aiEnabled());
        c.audit(a.tenant(),"SETTINGS_UPDATED","");
        return Result.ok(true);
    }
    @NeedsPermission("staff.manage") @PutMapping("/users/{id}/active") @Transactional public Result toggle(@PathVariable UUID id,@RequestParam boolean active) {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        Core.check(!id.equals(a.id()),"Cannot suspend current account");
        Core.check(c.db.update("update users set active=? where id=? and tenant_id=?",active,id,a.tenant())==1,"Account unavailable");
        if (!active)c.db.update("update refresh_tokens set revoked=true where user_id=?",id);
        c.audit(id,active?"ACCOUNT_ACTIVATED":"ACCOUNT_SUSPENDED","");
        return Result.ok(id);
    }
    @GetMapping("/recommendations/history") Result history() {
        var a=c.actor();
        var rows=c.db.queryForList("select id,result,created_at from ai_recommendations where tenant_id=? and customer_id=? order by created_at desc limit 30",a.tenant(),a.id());
        rows.forEach(r->r.put("result",c.open((String)r.get("result"))));
        return Result.ok(rows);
    }
    @NeedsPermission("report.read") @GetMapping("/reports") Result report() {
        var a=c.actor();
        a.require("TENANT_ADMIN","FINANCE_OFFICER","CLAIMS_MANAGER");
        return Result.ok(Map.of("claimStatuses",c.db.queryForList("select status,count(*) as quantity from claims where tenant_id=? group by status order by status",a.tenant()),
        "monthlyPremium",c.db.queryForList("select extract(year from created_at) as yr,extract(month from created_at) as mo,sum(amount) as premium from policy_payments where tenant_id=? group by extract(year from created_at),extract(month from created_at) order by yr,mo",a.tenant()),
        "productPerformance",c.db.queryForList("select v.name,count(p.id) as applications from product_versions v left join policies p on p.tenant_id=v.tenant_id and p.product_id=v.id where v.tenant_id=? group by v.name order by applications desc",a.tenant()),
        "outstandingSettlement",c.one("select coalesce(sum(approved_amount),0) as amount from claims where tenant_id=? and status in ('APPROVED','PARTIALLY_APPROVED','SETTLEMENT_PENDING')",a.tenant()).get("amount")));
    }
}
