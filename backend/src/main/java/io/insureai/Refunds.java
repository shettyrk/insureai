package io.insureai;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1")
class Refunds {
    final PaymentTransport transport;
    final Core c;
    final Gateway gateway;
    Refunds(Core c,PaymentTransport transport,Gateway gateway) {
        this.transport=transport;
        this.c=c;
        this.gateway=gateway;
    }
    record Request(@NotNull @Positive @Digits(integer=12,fraction=2)BigDecimal amount,@NotBlank @Size(max=1200)String reason) {
    }
    @NeedsPermission("payment.record") @PostMapping("/policies/{id}/refunds") @Transactional public Result request(@PathVariable UUID id,@Valid @RequestBody Request p) {
        var a=c.actor();
        a.require("FINANCE_OFFICER");
        var policy=c.one("select status from policies where id=? and tenant_id=? for update",id,a.tenant());
        Core.check("CANCELLED".equals(policy.get("status")),"An authorized cancellation is required");
        var payment=c.one("select provider_ref,amount,channel from policy_payments where tenant_id=? and policy_id=?",a.tenant(),id);
        Core.check("GATEWAY".equals(payment.get("channel"))&&p.amount().compareTo((BigDecimal)payment.get("amount"))<=0,"Refund exceeds captured payment or requires manual reconciliation");
        var prior=c.db.queryForList("select id,amount from payment_refunds where tenant_id=? and policy_id=?",a.tenant(),id);
        if (!prior.isEmpty()) {
            Core.check(p.amount().compareTo((BigDecimal)prior.getFirst().get("amount"))==0,"Conflicting request");
            return Result.ok(prior.getFirst().get("id"));
        }
        UUID ref=UUID.randomUUID();
        c.db.update("insert into payment_refunds(id,tenant_id,policy_id,provider_payment,amount,status,reason,created_by) values(?,?,?,?,?,'REQUESTED',?,?)",ref,a.tenant(),id,payment.get("provider_ref"),p.amount(),c.seal(p.reason()),a.id());
        c.audit(id,"REFUND_REQUESTED",p.reason());
        return Result.ok(ref);
    }
    @NeedsPermission("payment.record") @PostMapping("/refunds/{id}/send") @Transactional public Result send(@PathVariable UUID id)throws Exception {
        var a=c.actor();
        a.require("FINANCE_OFFICER");
        var r=c.one("select * from payment_refunds where tenant_id=? and id=? for update",a.tenant(),id);
        if (r.get("provider_ref")!=null)return Result.ok(r.get("provider_ref"));
        if (!gateway.configured())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Gateway is unconfigured");
        long amount=((BigDecimal)r.get("amount")).movePointRight(2).longValueExact();
        String payment=(String)r.get("provider_payment");
        Core.check(payment.matches("pay_[A-Za-z0-9]+"),"Invalid captured payment reference");
        var req=HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/payments/"+payment+"/refund")).timeout(Duration.ofSeconds(10)).header("Authorization",gateway.authorization()).header("Content-Type","application/json").header("X-Refund-Idempotency",id.toString()).POST(HttpRequest.BodyPublishers.ofString(c.json(Map.of("amount",amount,"speed","normal","receipt",id.toString())))).build();
        var res=transport.execute(req);
        if (res.statusCode()/100!=2)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Refund requires reconciliation or retry");
        var result=c.json.readTree(res.body());
        String ref=result.path("id").asText(),status=result.path("status").asText();
        Core.check(ref.matches("rfnd_[A-Za-z0-9]+")&&result.path("amount").asLong()==amount&&payment.equals(result.path("payment_id").asText())&&List.of("pending","processed","failed").contains(status),"Unexpected gateway result");
        c.db.update("update payment_refunds set status=?,provider_ref=? where tenant_id=? and id=?",status.toUpperCase(Locale.ROOT),ref,a.tenant(),id);
        c.audit((UUID)r.get("policy_id"),"REFUND_DISPATCHED",ref);
        return Result.ok(ref);
    }
    @GetMapping("/refunds") Result list() {
        var a=c.actor();
        a.require("FINANCE_OFFICER","TENANT_ADMIN");
        return Result.ok(c.db.queryForList("select id,policy_id,amount,status,provider_ref,created_at from payment_refunds where tenant_id=? order by created_at desc",a.tenant()));
    }
}
