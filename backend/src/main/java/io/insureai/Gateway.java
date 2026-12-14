package io.insureai;

import java.net.URI;
import java.net.http.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1")
class Gateway {
    final PaymentTransport transport;
    final Core c;
    final String key,secret,webhook;
    Gateway(Core c,PaymentTransport transport,@Value("${RAZORPAY_KEY_ID:}")String key,@Value("${RAZORPAY_KEY_SECRET:}")String secret,@Value("${RAZORPAY_WEBHOOK_SECRET:}")String webhook) {
        this.transport=transport;
        this.c=c;
        this.key=key;
        this.secret=secret;
        this.webhook=webhook;
    }
    boolean configured() {
        return !key.isBlank()&&!secret.isBlank();
    }
    String authorization() {
        return "Basic "+Base64.getEncoder().encodeToString((key+":"+secret).getBytes(StandardCharsets.UTF_8));
    }
    @PostMapping("/policies/{id}/payment-order") @Transactional public Result order(@PathVariable UUID id)throws Exception {
        c.requireSales();
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        var p=c.one("select * from policies where tenant_id=? and id=? and owner_id=? for update",a.tenant(),id,a.id());
        Core.check("AWAITING_PAYMENT".equals(p.get("status")),"Premium is not payable");
        if (key.isBlank()||secret.isBlank()||webhook.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Gateway is unconfigured");
        var existing=c.db.queryForList("select order_ref from gateway_orders where tenant_id=? and policy_id=?",String.class,a.tenant(),id);
        long amount=((BigDecimal)p.get("price")).movePointRight(2).longValueExact();
        String ref;
        if (existing.isEmpty()) {
            var req=HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/orders")).timeout(Duration.ofSeconds(10)).header("Authorization","Basic "+Base64.getEncoder().encodeToString((key+":"+secret).getBytes(StandardCharsets.UTF_8))).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(c.json(Map.of("currency","INR","amount",amount,"receipt",id.toString())))).build();
            var res=transport.execute(req);
            if (res.statusCode()!=200)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Gateway unavailable");
            var data=c.json.readTree(res.body());
            ref=data.path("id").asText();
            Core.check(ref.matches("order_[a-zA-Z0-9]+")&&data.path("amount").asLong()==amount&&"INR".equals(data.path("currency").asText()),"Invalid gateway response");
            c.db.update("insert into gateway_orders values(?,?,?,?,?)",UUID.randomUUID(),a.tenant(),id,ref,amount);
        } else ref=existing.getFirst();
        return Result.ok(Map.of("order_id",ref,"key",key,"currency","INR","amount",amount));
    }
    @PostMapping("/payments/webhook") @Transactional public Result captured(@RequestHeader(value="X-Razorpay-Signature",defaultValue="")String signature,@RequestBody byte[] body)throws Exception {
        if (webhook.isBlank()||!signature.matches("[0-9a-fA-F]{64}"))throw Identity.denied();
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(webhook.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        if (!MessageDigest.isEqual(mac.doFinal(body),HexFormat.of().parseHex(signature)))throw Identity.denied();
        var event=c.json.readTree(body);
        if (!"payment.captured".equals(event.path("event").asText()))return Result.ok("ignored");
        var pay=event.at("/payload/payment/entity");
        var order=c.one("select * from gateway_orders where order_ref=?",pay.path("order_id").asText());
        UUID tenant=(UUID)order.get("tenant_id"),id=(UUID)order.get("policy_id");
        Maintenance.scope(c,tenant);
        var policy=c.one("select * from policies where tenant_id=? and id=? for update",tenant,id);
        Core.check("INR".equals(pay.path("currency").asText())&&pay.path("amount").asLong(-1)==(long)order.get("amount_minor")&&"captured".equals(pay.path("status").asText()),"Payment mismatch");
        String ref=pay.path("id").asText();
        Core.check(ref.matches("pay_[a-zA-Z0-9]+"),"Invalid payment reference");
        var previous=c.db.queryForList("select provider_ref from policy_payments where tenant_id=? and policy_id=?",String.class,tenant,id);
        if (!previous.isEmpty()) {
            Core.check(previous.getFirst().equals(ref),"Conflicting settlement");
            return Result.ok(id);
        }
        Core.check("AWAITING_PAYMENT".equals(policy.get("status")),"Policy is not payable");
        c.db.update("insert into policy_payments(id,tenant_id,policy_id,provider_ref,amount,channel) values(?,?,?,?,?,'GATEWAY')",UUID.randomUUID(),tenant,id,ref,policy.get("price"));
        var start=Servicing.coverageStart(c,tenant,id);
        int months=c.db.queryForObject("select duration_months from product_versions where id=? and tenant_id=?",Integer.class,policy.get("product_id"),tenant);
        c.db.update("update policies set status='ACTIVE',effective_from=?,effective_until=? where tenant_id=? and id=?",start,start.plusMonths(months).minusDays(1),tenant,id);
        c.notifyFor(tenant,id,(UUID)policy.get("owner_id"),"Payment captured and policy issued");
        c.db.update("insert into provider_audit(id,tenant_id,policy_id,provider,event,reference) values(?,?,?,'RAZORPAY','PAYMENT_CAPTURED',?)",UUID.randomUUID(),tenant,id,ref);
        c.db.update("insert into system_events(id,tenant_id,subject,kind) values(?,?,?,'POLICY_ISSUED')",UUID.randomUUID(),tenant,id);
        return Result.ok(id);
    }
}
