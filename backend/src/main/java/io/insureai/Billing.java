package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
class Billing {
    final Core c;
    Billing(Core c) {
        this.c=c;
    }
    record Plan(@NotNull @Pattern(regexp="[A-Z0-9_-]{1,40}")String code,@NotBlank @Size(max=120)String label,@NotNull @PositiveOrZero BigDecimal monthly,@NotNull @PositiveOrZero BigDecimal annual) {
    }
    @NeedsPermission("billing.manage") @PostMapping("/subscription-plans") @Transactional public Result plan(@Valid @RequestBody Plan p) {
        c.actor().require("SUPER_ADMIN");
        UUID id=UUID.randomUUID();
        c.db.update("insert into subscription_plans values(?,?,?,?,?)",id,p.code(),p.label(),p.monthly(),p.annual());
        c.audit(id,"PLAN_CREATED",p.code());
        return Result.ok(Map.of("id",id));
    }
    @GetMapping("/subscription-plans") Result plans() {
        c.actor().require("SUPER_ADMIN","TENANT_ADMIN");
        return Result.ok(c.db.queryForList("select * from subscription_plans order by code"));
    }
    @NeedsPermission("billing.manage") @PostMapping("/tenants/{id}/invoice") @Transactional public Result invoice(@PathVariable UUID id,@RequestParam UUID planId,@RequestParam String frequency,@RequestParam LocalDate start) {
        c.actor().require("SUPER_ADMIN");
        Core.check(List.of("MONTHLY","ANNUAL").contains(frequency),"Unknown billing period");
        c.one("select id from tenants where id=? and slug<>'platform' for update",id);
        var plan=c.one("select * from subscription_plans where id=?",planId);
        LocalDate end=start.plusMonths(frequency.equals("MONTHLY")?1:12).minusDays(1);
        Core.check(c.db.queryForObject("select count(*) from billing_invoices where tenant_id=? and period_start<=? and period_end>=?",Long.class,id,end,start)==0,"Period overlaps an existing invoice");
        UUID invoice=UUID.randomUUID();
        c.db.update("insert into billing_invoices(id,tenant_id,plan_id,period_start,period_end,amount,frequency) values(?,?,?,?,?,?,?)",invoice,id,planId,start,end,plan.get(frequency.equals("MONTHLY")?"monthly":"annual"),frequency);
        c.db.update("update tenants set subscription=?,subscription_until=? where id=?",frequency,end,id);
        c.audit(invoice,"INVOICE_CREATED",id.toString());
        return Result.ok(Map.of("id",invoice));
    }
    @GetMapping("/invoices") Result invoices() {
        var a=c.actor();
        a.require("TENANT_ADMIN","SUPER_ADMIN");
        return Result.ok(a.is("SUPER_ADMIN")?c.db.queryForList("select * from billing_invoices order by created_at desc"):c.db.queryForList("select * from billing_invoices where tenant_id=? order by created_at desc",a.tenant()));
    }
}
