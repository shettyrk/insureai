package io.insureai;

import java.time.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
class Servicing {
    final Core c;
    final Catalog catalog;
    final Cases cases;
    Servicing(Core c,Catalog catalog,Cases cases) {
        this.c=c;
        this.catalog=catalog;
        this.cases=cases;
    }
    Map<String,Object> policy(UUID id) {
        var a=c.actor();
        if (a.customer())return c.one("select * from policies where tenant_id=? and id=? and owner_id=?",a.tenant(),id,a.id());
        a.require("TENANT_ADMIN","UNDERWRITER","INSURANCE_AGENT","FINANCE_OFFICER","CLAIMS_OFFICER","CLAIMS_MANAGER");
        return c.one("select * from policies where tenant_id=? and id=?",a.tenant(),id);
    }
    @GetMapping("/policies/{id}/certificate") ResponseEntity<byte[]> certificate(@PathVariable UUID id)throws Exception {
        var p=policy(id);
        Core.check(p.get("external_ref")==null,"Request the certificate from your insurer");
        Core.check(p.get("effective_from")!=null,"Policy has not been issued");
        String product=c.json.readTree((String)p.get("snapshot")).get("name").asText();
        String doc="InsureAI | Policy certificate\n\nPolicy number: "+id+"\nProduct: "+product+"\nEffective from: "+p.get("effective_from")+"\nEffective until: "+p.get("effective_until")+"\nPremium (INR): "+p.get("price")+"\n\nTerms at issue\n"+c.json.readTree((String)p.get("snapshot")).get("terms").asText();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Content-Disposition","attachment; filename=policy-"+id+".txt").contentType(MediaType.TEXT_PLAIN).body(doc.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    @NeedsPermission("policy.apply") @PostMapping("/policies/{id}/renew") @Transactional public Result renew(@PathVariable UUID id,@Valid @RequestBody Catalog.Risk risk) {
        c.requireSales();
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        var old=policy(id);
        c.one("select id from policies where id=? and tenant_id=? for update",id,a.tenant());
        Core.check("ACTIVE".equals(old.get("status")),"Only issued policies can be renewed");
        var existing=c.db.queryForList("select application from policy_renewals where tenant_id=? and prior_policy=?",UUID.class,a.tenant(),id);
        if (!existing.isEmpty())return Result.ok(Map.of("id",existing.getFirst()));
        var product=catalog.product((UUID)old.get("product_id"));
        var current=c.one("select id from product_versions where tenant_id=? and code=? and status='PUBLISHED'",a.tenant(),product.get("code"));
        Result application=catalog.apply(new Catalog.Application((UUID)current.get("id"),risk),null);
        Object ref=((Map<?,?>)application.data()).get("id");
        c.db.update("insert into policy_renewals(tenant_id,prior_policy,application) values(?,?,?)",a.tenant(),id,ref);
        c.audit(id,"RENEWAL_REQUESTED",ref.toString());
        return application;
    }
    static LocalDate coverageStart(Core c,UUID tenant,UUID application) {
        var rows=c.db.queryForList("select p.effective_until from policies p join policy_renewals r on r.prior_policy=p.id and r.tenant_id=p.tenant_id where r.tenant_id=? and r.application=?",java.sql.Date.class,tenant,application);
        LocalDate today=LocalDate.now(ZoneOffset.UTC);
        return rows.isEmpty()||rows.getFirst().toLocalDate().isBefore(today)?today:rows.getFirst().toLocalDate().plusDays(1);
    }
    record Change(@NotNull @Pattern(regexp="CANCELLATION|ENDORSEMENT")String kind,@NotBlank @Size(max=3000)String reason) {
    }
    @PostMapping("/policies/{id}/changes") @Transactional public Result request(@PathVariable UUID id,@Valid @RequestBody Change change) {
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        Core.check("ACTIVE".equals(policy(id).get("status")),"An active policy is required");
        UUID ref=UUID.randomUUID();
        c.db.update("insert into policy_changes(id,tenant_id,policy_id,kind,reason,status) values(?,?,?,?,?,'REQUESTED')",ref,a.tenant(),id,change.kind(),c.seal(change.reason()));
        c.audit(id,change.kind()+"_REQUESTED",change.reason());
        return Result.ok(Map.of("id",ref));
    }
    @GetMapping("/policies/{id}/changes") Result changes(@PathVariable UUID id) {
        policy(id);
        var rows=c.db.queryForList("select id,kind,reason,status,created_at from policy_changes where tenant_id=? and policy_id=? order by created_at",c.actor().tenant(),id);
        rows.forEach(r->r.put("reason",c.open((String)r.get("reason"))));
        return Result.ok(rows);
    }
    @NeedsPermission("policy.underwrite") @PostMapping("/policy-changes/{id}/review") @Transactional public Result review(@PathVariable UUID id,@RequestParam boolean approve,@Valid @RequestBody Catalog.Reason note) {
        var a=c.actor();
        a.require("UNDERWRITER");
        var change=c.one("select * from policy_changes where tenant_id=? and id=? for update",a.tenant(),id);
        Core.check("REQUESTED".equals(change.get("status")),"Already reviewed");
        UUID policy=(UUID)change.get("policy_id");
        var p=c.one("select * from policies where tenant_id=? and id=? for update",a.tenant(),policy);
        Core.check("ACTIVE".equals(p.get("status")),"Policy inactive");
        if (approve) {
            LocalDate today=LocalDate.now(ZoneOffset.UTC);
            c.db.update("insert into policy_history(id,tenant_id,policy_id,kind,narrative,effective_date) values(?,?,?,?,?,?)",UUID.randomUUID(),a.tenant(),policy,change.get("kind"),c.seal(note.reason()),today);
            if ("CANCELLATION".equals(change.get("kind")))c.db.update("update policies set status='CANCELLED',effective_until=least(effective_until,?) where tenant_id=? and id=?",today,a.tenant(),policy);
        }
        c.db.update("update policy_changes set status=? where tenant_id=? and id=?",approve?"APPROVED":"DECLINED",a.tenant(),id);
        c.audit(policy,"POLICY_CHANGE_REVIEW",note.reason());
        c.notify(policy,(UUID)p.get("owner_id"),"Policy change reviewed");
        return Result.ok(id);
    }
    @NeedsPermission("product.manage") @PutMapping("/products/{id}/checklist") @Transactional public Result checklist(@PathVariable UUID id,@RequestBody List<String> labels) {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        var p=c.one("select status from product_versions where tenant_id=? and id=? for update",a.tenant(),id);
        Core.check("DRAFT".equals(p.get("status"))&&labels.size()<=40&&labels.stream().allMatch(l->l!=null&&l.matches("[A-Za-z0-9 _-]{1,90}")),"Invalid draft checklist");
        c.db.update("delete from required_documents where tenant_id=? and product_id=?",a.tenant(),id);
        for (var label:new LinkedHashSet<>(labels))c.db.update("insert into required_documents values(?,?,?)",a.tenant(),id,label);
        c.audit(id,"CHECKLIST_UPDATED","");
        return Result.ok(id);
    }
    static List<String> endorsements(Core c,UUID policy,Object date) {
        return c.db.queryForList("select narrative from policy_history where tenant_id=? and policy_id=? and kind='ENDORSEMENT' and effective_date<=? order by effective_date,created_at",String.class,c.actor().tenant(),policy,date).stream().map(c::open).toList();
    }
    static Set<String> insurerChecklist(com.fasterxml.jackson.databind.JsonNode snapshot,String kind) {
        var required=new LinkedHashSet<String>();
        snapshot.path("requiredDocuments").forEach(label->required.add(label.asText()));
        snapshot.path("documentsByClaimType").path(kind).forEach(label->required.add(label.asText()));
        return required;
    }
    static List<String> missing(Core c,UUID claim,UUID policy) {
        return missing(c,c.actor().tenant(),claim,policy);
    }
    /** Outstanding checklist labels for a claim; usable outside a request, e.g. by scheduled jobs. */
    static List<String> missing(Core c,UUID tenant,UUID claim,UUID policy) {
        var row=c.one("select external_ref,snapshot from policies where tenant_id=? and id=?",tenant,policy);
        if(row.get("external_ref")!=null) {
            var uploaded=new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
            uploaded.addAll(c.db.queryForList("select label from documents where tenant_id=? and claim_id=?",String.class,tenant,claim));
            var snapshot=c.snapshot(row);
            var kind=c.one("select kind from claims where id=? and policy_id=? and tenant_id=?",claim,policy,tenant).get("kind").toString();
            return insurerChecklist(snapshot,kind).stream().filter(label->!uploaded.contains(label)).toList();
        }
        return c.db.queryForList("select r.label from required_documents r join policies p on p.product_id=r.product_id and p.tenant_id=r.tenant_id where p.id=? and r.tenant_id=? and not exists(select 1 from documents d where d.tenant_id=r.tenant_id and d.claim_id=? and lower(d.label)=lower(r.label)) order by r.label",String.class,policy,tenant,claim);
    }
    @GetMapping("/claims/{id}/missing") Result missing(@PathVariable UUID id) {
        return Result.ok(missing(c,id,(UUID)cases.claim(id,false).get("policy_id")));
    }
    @PostMapping("/claims/{id}/notes") @Transactional public Result note(@PathVariable UUID id,@Valid @RequestBody Catalog.Reason note) {
        var a=c.actor();
        a.require("CLAIMS_MANAGER","CLAIMS_OFFICER","FRAUD_INVESTIGATOR");
        cases.claim(id,false);
        c.db.update("insert into claim_notes(id,tenant_id,claim_id,author,content) values(?,?,?,?,?)",UUID.randomUUID(),a.tenant(),id,a.id(),c.seal(note.reason()));
        c.audit(id,"INTERNAL_NOTE_ADDED","");
        return Result.ok(id);
    }
    @GetMapping("/claims/{id}/notes") Result notes(@PathVariable UUID id) {
        var a=c.actor();
        a.require("CLAIMS_MANAGER","CLAIMS_OFFICER","FRAUD_INVESTIGATOR");
        cases.claim(id,false);
        var notes=c.db.queryForList("select author,content,created_at from claim_notes where tenant_id=? and claim_id=? order by created_at",a.tenant(),id);
        notes.forEach(n->n.put("content",c.open((String)n.get("content"))));
        return Result.ok(notes);
    }
    @GetMapping("/claims/{id}/history") Result history(@PathVariable UUID id) {
        cases.claim(id,false);
        var rows=c.db.queryForList("select from_status,to_status,reason,approved_amount,created_at from claim_history where tenant_id=? and claim_id=? order by created_at",c.actor().tenant(),id);
        rows.forEach(r->r.put("reason",c.open((String)r.get("reason"))));
        return Result.ok(rows);
    }
}
