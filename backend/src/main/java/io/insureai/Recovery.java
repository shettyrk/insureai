package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/auth")
class Recovery {
    final Identity identity;
    final Delivery delivery;
    final Core c;
    Recovery(Identity identity,Delivery delivery,Core c) {
        this.identity=identity;
        this.delivery=delivery;
        this.c=c;
    }
    record Challenge(@NotBlank String workspace,@NotBlank @Email String email,@NotNull @Pattern(regexp="VERIFY|RESET")String purpose) {
    }
    record Confirm(@NotBlank @Size(max=100)String token,@Size(min=12,max=72)String newPassword) {
    }
    @PostMapping("/challenge") @Transactional public Result challenge(@Valid @RequestBody Challenge p) {
        delivery.throttle(p.workspace(),p.email());
        if (!delivery.mailConfigured())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"Email service unavailable");
        var users=c.db.queryForList("select u.id from users u join tenants t on t.id=u.tenant_id where t.slug=? and u.email=? and t.active=true and u.active=true",UUID.class,p.workspace(),p.email().trim().toLowerCase(Locale.ROOT));
        if (!users.isEmpty()) {
            String token=identity.secureCode();
            c.db.update("insert into identity_challenges values(?,?,?,?)",identity.hash(token),users.getFirst(),p.purpose(),java.sql.Timestamp.from(Instant.now().plusSeconds(900)));
            delivery.email(p.email(),"InsureAI account confirmation","Enter this single-use code in the workspace within 15 minutes.\n"+token);
        }
        return Result.ok("If the account is active, an email will arrive shortly.");
    }
    @PostMapping("/confirm") @Transactional public Result confirm(@Valid @RequestBody Confirm p) {
        var r=c.one("select user_id,purpose from identity_challenges where digest=? and expires_at>current_timestamp for update",identity.hash(p.token()));
        if ("RESET".equals(r.get("purpose"))) {
            Core.check(p.newPassword()!=null&&p.newPassword().getBytes(StandardCharsets.UTF_8).length<=72,"Enter a new password");
            c.db.update("update users set password_hash=? where id=?",identity.hashPassword(p.newPassword()),r.get("user_id"));
            c.db.update("update refresh_tokens set revoked=true where user_id=?",r.get("user_id"));
        } else c.db.update("update users set verified=true where id=?",r.get("user_id"));
        c.db.update("delete from identity_challenges where user_id=? and purpose=?",r.get("user_id"),r.get("purpose"));
        return Result.ok(true);
    }
}
