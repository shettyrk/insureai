package io.insureai;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
@Service
@EnableScheduling
class Delivery {
    final Core c;
    final ObjectProvider<JavaMailSender> smtp;
    final String sender,broker,auth;
    final boolean rateLimit;
    final StringRedisTemplate redis;
    Delivery(Core c,ObjectProvider<JavaMailSender> smtp,StringRedisTemplate redis,@Value("${MAIL_FROM:insureai@localhost}")String sender,@Value("${BROKER_HTTP_URL:}")String broker,@Value("${BROKER_USER:}")String username,@Value("${BROKER_PASSWORD:}")String password,@Value("${REDIS_RATE_LIMIT:false}")boolean rateLimit) {
        this.c=c;
        this.smtp=smtp;
        this.redis=redis;
        this.sender=sender;
        this.broker=broker;
        this.auth=Base64.getEncoder().encodeToString((username+":"+password).getBytes(StandardCharsets.UTF_8));
        this.rateLimit=rateLimit;
    }
    void throttle(String workspace,String email) {
        if (!rateLimit)return;
        var script=new DefaultRedisScript<>("local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],300) end; return n",Long.class);
        String name="insureai:"+Core.digest(workspace.getBytes(StandardCharsets.UTF_8))+":auth:"+Core.digest(email.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        Long n=redis.execute(script,List.of(name));
        if (n==null||n>15)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Please retry later");
    }
    boolean mailConfigured() {
        var mail=smtp.getIfAvailable();
        return mail instanceof org.springframework.mail.javamail.JavaMailSenderImpl impl&&impl.getHost()!=null&&!impl.getHost().isBlank();
    }
    void email(String address,String subject,String body) {
        var mail=smtp.getIfAvailable();
        if (mail==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Email service unavailable");
        var m=new SimpleMailMessage();
        m.setFrom(sender);
        m.setTo(address);
        m.setSubject(subject);
        m.setText(body);
        mail.send(m);
    }
    @Scheduled(fixedDelayString="${EVENT_INTERVAL_MS:10000}") @Transactional public void publish() {
        if (broker.isBlank())return;
        var events=c.db.queryForList("select * from system_events where status='READY' and next_attempt<=current_timestamp order by created_at limit 10 for update skip locked");
        for (var e:events) {
            int attempt=(int)e.get("attempts")+1;
            try {
                String event=c.json(Map.of("eventId",e.get("id"),"tenantId",e.get("tenant_id"),"subject",e.get("subject"),"type",e.get("kind")));
                var req=HttpRequest.newBuilder(URI.create(broker+"/api/exchanges/%2F/amq.default/publish")).timeout(Duration.ofSeconds(4)).header("Content-Type","application/json").header("Authorization","Basic "+auth).POST(HttpRequest.BodyPublishers.ofString(c.json(Map.of("properties",Map.of("delivery_mode",2),"routing_key","insureai.events","payload",event,"payload_encoding","string")))).build();
                var response=HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
                if (response.statusCode()!=200||!c.json.readTree(response.body()).path("routed").asBoolean())throw new IllegalStateException("Event not routed");
                c.db.update("update system_events set status='SENT',attempts=? where id=?",attempt,e.get("id"));
            } catch (Exception ex) {
                c.db.update("update system_events set status=?,attempts=?,next_attempt=? where id=?",attempt>=5?"DEAD":"READY",attempt,java.sql.Timestamp.from(Instant.now().plusSeconds(5L<<attempt)),e.get("id"));
            }
        }
    }
}
