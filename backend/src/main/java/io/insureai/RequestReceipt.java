package io.insureai;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
record RequestReceipt(Core core,String operation,UUID key,String digest) {
    static RequestReceipt forBody(Core c,String name,UUID key,Object body) {
        return new RequestReceipt(c,name,key,Core.digest(c.json(body).getBytes(StandardCharsets.UTF_8)));
    }
    UUID previous() {
        if (key==null)return null;
        var a=core.actor();
        core.one("select id from users where tenant_id=? and id=? for update",a.tenant(),a.id());
        var rows=core.db.queryForList("select digest,result_id from request_receipts where tenant_id=? and user_id=? and operation=? and request_key=?",a.tenant(),a.id(),operation,key);
        if (rows.isEmpty())return null;
        if (!digest.equals(rows.getFirst().get("digest")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Request key was used with another payload");
        return (UUID)rows.getFirst().get("result_id");
    }
    void record(UUID id) {
        if (key==null)return;
        var a=core.actor();
        core.db.update("insert into request_receipts(tenant_id,user_id,operation,request_key,digest,result_id) values(?,?,?,?,?,?)",a.tenant(),a.id(),operation,key,digest,id);
    }
}
