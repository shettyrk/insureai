package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
@RestController
@RequestMapping("/api/v1")
class CustomerIntake {
    final Core c;
    final Evidence evidence;
    CustomerIntake(Core c,Evidence evidence) {
        this.c=c;
        this.evidence=evidence;
    }
    record Address(@NotBlank @Size(max=32)String label,@NotBlank @Size(max=1200)String address) {
    }
    record Member(@NotBlank @Size(max=150)String name,@NotBlank @Size(max=80)String relationship,@Min(0) @Max(120)int age,boolean nominee) {
    }
    record Consent(@NotNull @Pattern(regexp="PROFILE|HEALTH|KYC|AI")String purpose,boolean granted) {
    }
    @PostMapping("/profile/consents") @Transactional public Result consent(@Valid @RequestBody Consent p) {
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        c.one("select id from users where id=? and tenant_id=? for update",a.id(),a.tenant());
        c.db.update("insert into consent_records(id,tenant_id,customer_id,purpose,granted) values(?,?,?,?,?)",UUID.randomUUID(),a.tenant(),a.id(),p.purpose(),p.granted());
        if (!p.granted()&&"HEALTH".equals(p.purpose())) {
            var rows=c.db.queryForList("select encrypted_profile from customer_profiles where tenant_id=? and user_id=?",String.class,a.tenant(),a.id());
            if (!rows.isEmpty())try {
                var json=(com.fasterxml.jackson.databind.node.ObjectNode)c.json.readTree(c.open(rows.getFirst()));
                json.remove("health");
                c.db.update("update customer_profiles set encrypted_profile=? where tenant_id=? and user_id=?",c.seal(json.toString()),a.tenant(),a.id());
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        }
        c.audit(a.id(),"CONSENT_"+(p.granted()?"GRANTED":"WITHDRAWN"),p.purpose());
        return Result.ok(p);
    }
    @PostMapping("/profile/addresses") @Transactional public Result address(@Valid @RequestBody Address address) {
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        UUID id=UUID.randomUUID();
        c.db.update("insert into customer_addresses values(?,?,?,?,?)",id,a.tenant(),a.id(),address.label(),c.seal(address.address()));
        c.audit(a.id(),"ADDRESS_ADDED","");
        return Result.ok(id);
    }
    @PostMapping("/profile/family") @Transactional public Result family(@Valid @RequestBody Member p) {
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        UUID id=UUID.randomUUID();
        c.db.update("insert into family_members values(?,?,?,?)",id,a.tenant(),a.id(),c.seal(c.json(p)));
        c.audit(a.id(),"FAMILY_MEMBER_ADDED","");
        return Result.ok(id);
    }
    @GetMapping("/profile/intake") Result intake() {
        var a=c.actor();
        var addresses=c.db.queryForList("select id,label,protected_address from customer_addresses where tenant_id=? and customer_id=?",a.tenant(),a.id());
        addresses.forEach(r->r.put("address",c.open((String)r.remove("protected_address"))));
        var family=c.db.queryForList("select protected_details from family_members where tenant_id=? and customer_id=?",String.class,a.tenant(),a.id()).stream().map(c::open).toList();
        return Result.ok(Map.of("addresses",addresses,"family",family,"consents",c.db.queryForList("select purpose,granted,created_at from consent_records where tenant_id=? and customer_id=? order by created_at desc",a.tenant(),a.id()),"activity",c.db.queryForList("select action,created_at from audit_logs where tenant_id=? and subject=? order by created_at desc limit 50",a.tenant(),a.id())));
    }
    @PostMapping("/profile/kyc/documents") @Transactional public Result upload(@RequestParam String kind,@RequestPart MultipartFile file)throws Exception {
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        Core.check(List.of("IDENTITY","ADDRESS","CORPORATE").contains(kind)&&file.getSize()>0&&file.getSize()<=8*1024*1024,"Invalid KYC evidence");
        c.one("select id from users where id=? and tenant_id=? for update",a.id(),a.tenant());
        var consent=c.db.queryForList("select granted from consent_records where tenant_id=? and customer_id=? and purpose='KYC' order by created_at desc limit 1",Boolean.class,a.tenant(),a.id());
        Core.check(!consent.isEmpty()&&consent.getFirst(),"KYC processing consent required");
        byte[] bytes=file.getBytes();
        String mime=Evidence.mime(bytes);
        Core.check(mime.equals(file.getContentType()),"File type mismatch");
        evidence.scan(bytes);
        UUID id=UUID.randomUUID();
        String content=evidence.storeBytes(a.tenant()+"/kyc/"+a.id()+"/"+id,bytes);
        c.db.update("insert into customer_documents(id,tenant_id,customer_id,kind,mime,protected_content,digest) values(?,?,?,?,?,?,?)",id,a.tenant(),a.id(),kind,mime,content,Core.digest(bytes));
        c.db.update("delete from customer_kyc where tenant_id=? and customer_id=?",a.tenant(),a.id());
        c.db.update("insert into customer_kyc(tenant_id,customer_id,status) values(?,?,'PENDING')",a.tenant(),a.id());
        c.audit(a.id(),"KYC_SUBMITTED",kind);
        return Result.ok(id);
    }
    void scope(UUID customer) {
        var a=c.actor();
        if (a.customer()) {
            if (!a.id().equals(customer))throw Cases.unavailable();
        } else a.require("TENANT_ADMIN","UNDERWRITER");
    }
    @GetMapping("/customers/{id}/kyc") Result kyc(@PathVariable UUID id) {
        scope(id);
        var a=c.actor();
        var rows=c.db.queryForList("select status,protected_reason from customer_kyc where customer_id=? and tenant_id=?",id,a.tenant());
        for (var r:rows) {
            Object value=r.remove("protected_reason");
            if (value!=null)r.put("reason",c.open((String)value));
        }
        return Result.ok(Map.of("review",rows,"documents",c.db.queryForList("select id,kind,mime,created_at from customer_documents where tenant_id=? and customer_id=?",a.tenant(),id)));
    }
    @GetMapping("/kyc/documents/{id}") ResponseEntity<byte[]> download(@PathVariable UUID id)throws Exception {
        var row=c.one("select customer_id,mime,protected_content as content from customer_documents where tenant_id=? and id=?",c.actor().tenant(),id);
        scope((UUID)row.get("customer_id"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Content-Disposition","attachment; filename="+id).contentType(MediaType.parseMediaType((String)row.get("mime"))).body(evidence.bytes(row));
    }
    @PostMapping("/customers/{id}/kyc/review") @Transactional public Result review(@PathVariable UUID id,@RequestParam boolean approve,@Valid @RequestBody Catalog.Reason note) {
        var a=c.actor();
        a.require("TENANT_ADMIN","UNDERWRITER");
        Core.check(c.db.update("update customer_kyc set status=?,reviewed_by=?,protected_reason=?,updated_at=current_timestamp where tenant_id=? and customer_id=? and status='PENDING'",approve?"VERIFIED":"INFORMATION_REQUIRED",a.id(),c.seal(note.reason()),a.tenant(),id)==1,"No pending KYC");
        c.audit(id,"KYC_REVIEWED",note.reason());
        c.notify(id,id,"KYC review completed");
        return Result.ok(id);
    }
}
