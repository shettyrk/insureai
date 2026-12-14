package io.insureai;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
@RestController
@RequestMapping("/api/v1/auth/sessions")
class Sessions {
    final Core c;
    Sessions(Core c) {
        this.c=c;
    }
    @GetMapping Result list() {
        var a=c.actor();
        return Result.ok(c.db.queryForList("select id,expires_at from refresh_tokens where user_id=? and revoked=false and expires_at>current_timestamp order by expires_at desc",a.id()));
    }
    @DeleteMapping("/{id}") @Transactional public Result revoke(@PathVariable UUID id) {
        var a=c.actor();
        Core.check(c.db.update("update refresh_tokens set revoked=true where id=? and user_id=? and revoked=false",id,a.id())==1,"Session unavailable");
        c.audit(a.id(),"SESSION_REVOKED",id.toString());
        return Result.ok(id);
    }
}
