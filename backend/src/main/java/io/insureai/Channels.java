package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1")
class Channels {
    final Core c;
    final Delivery delivery;
    final String account,token,from,verify;
    Channels(Core c,Delivery delivery,@Value("${TWILIO_ACCOUNT_SID:}")String account,@Value("${TWILIO_AUTH_TOKEN:}")String token,@Value("${TWILIO_FROM:}")String from,@Value("${TWILIO_VERIFY_SERVICE:}")String verify) {
        this.c=c;
        this.delivery=delivery;
        this.account=account;
        this.token=token;
        this.from=from;
        this.verify=verify;
    }
    record Phone(@NotNull @Pattern(regexp="\\+[1-9][0-9]{7,14}")String phone) {
    }
    record Preferences(boolean email,boolean sms,@Pattern(regexp="\\+[1-9][0-9]{7,14}")String phone,@Pattern(regexp="[0-9]{4,10}")String code) {
    }
    com.fasterxml.jackson.databind.JsonNode send(String path,Map<String,String> params)throws Exception {
        if (account.isBlank()||token.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SMS provider unavailable");
        String form=params.entrySet().stream().map(e->e.getKey()+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(java.util.stream.Collectors.joining("&"));
        var req=HttpRequest.newBuilder(URI.create(path)).timeout(Duration.ofSeconds(8)).header("Authorization","Basic "+Base64.getEncoder().encodeToString((account+":"+token).getBytes(StandardCharsets.UTF_8))).header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build();
        var res=HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
        if (res.statusCode()/100!=2)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Notification provider rejected request");
        return c.json.readTree(res.body());
    }
    @PostMapping("/notifications/verify-phone") Result verify(@Valid @RequestBody Phone p)throws Exception {
        if (verify.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Phone verification unavailable");
        var a=c.actor();
        delivery.throttle(a.tenant().toString(),a.id().toString());
        send("https://verify.twilio.com/v2/Services/"+verify+"/Verifications",Map.of("To",p.phone(),"Channel","sms"));
        return Result.ok("Verification requested");
    }
    @PutMapping("/notifications/preferences") @Transactional public Result preferences(@Valid @RequestBody Preferences p)throws Exception {
        var a=c.actor();
        var user=c.one("select verified from users where id=? and tenant_id=? for update",a.id(),a.tenant());
        Core.check(!p.email()||Boolean.TRUE.equals(user.get("verified")),"Verify account email first");
        if (p.sms()) {
            Core.check(!verify.isBlank()&&p.phone()!=null&&p.code()!=null,"Phone verification required");
            var check=send("https://verify.twilio.com/v2/Services/"+verify+"/VerificationCheck",Map.of("To",p.phone(),"Code",p.code()));
            Core.check("approved".equals(check.path("status").asText()),"Phone verification unsuccessful");
        }
        c.db.update("delete from notification_preferences where tenant_id=? and user_id=?",a.tenant(),a.id());
        c.db.update("insert into notification_preferences values(?,?,?,?,?)",a.tenant(),a.id(),p.sms()?c.seal(p.phone()):null,p.email(),p.sms());
        c.audit(a.id(),"NOTIFICATION_PREFERENCES_UPDATED","");
        return Result.ok(true);
    }
    @Scheduled(fixedDelayString="${DELIVERY_INTERVAL_MS:15000}") @Transactional public void dispatch() {
        var queue=c.db.queryForList("select * from notification_deliveries where status='READY' and next_attempt<=current_timestamp order by next_attempt limit 5 for update skip locked");
        for (var job:queue) {
            int attempts=(int)job.get("attempts")+1;
            try {
                var target=c.db.queryForList("select u.email,p.protected_phone,p.email_enabled,p.sms_enabled from users u join tenants t on t.id=u.tenant_id join notification_preferences p on p.tenant_id=u.tenant_id and p.user_id=u.id where u.id=? and u.tenant_id=? and u.active=true and t.active=true",job.get("recipient"),job.get("tenant_id"));
                boolean email="EMAIL".equals(job.get("channel"));
                String state="CANCELLED";
                if (!target.isEmpty()&&Boolean.TRUE.equals(target.getFirst().get(email?"email_enabled":"sms_enabled"))) {
                    String body="You have an insurance workspace update. Sign in to read your private notification.";
                    if (email)delivery.email((String)target.getFirst().get("email"),"InsureAI workspace update",body);
                    else send("https://api.twilio.com/2010-04-01/Accounts/"+account+"/Messages.json",Map.of("To",c.open((String)target.getFirst().get("protected_phone")),"From",from,"Body",body));
                    state="SENT";
                }
                c.db.update("update notification_deliveries set status=?,attempts=? where id=?",state,attempts,job.get("id"));
            } catch (Exception ex) {
                c.db.update("update notification_deliveries set attempts=?,status=?,next_attempt=? where id=?",attempts,attempts>=5?"DEAD":"READY",java.sql.Timestamp.from(Instant.now().plusSeconds(10L<<attempts)),job.get("id"));
            }
        }
    }
}
