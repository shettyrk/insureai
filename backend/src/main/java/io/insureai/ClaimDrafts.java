package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/claim-drafts")
class ClaimDrafts {
    record Draft(@NotNull UUID policyId, @Pattern(regexp="MOTOR|CASHLESS|REIMBURSEMENT") String kind,
                 @PastOrPresent LocalDate incidentDate, @Size(max=6000) String description,
                 @Positive @Digits(integer=12,fraction=2) BigDecimal amount) {}
    final Core core;
    final Cases cases;
    final Validator validator;
    ClaimDrafts(Core core, Cases cases, Validator validator) {
        this.core=core;
        this.cases=cases;
        this.validator=validator;
    }
    Map<String,Object> draft(UUID id) {
        var actor=core.actor();
        actor.require("CUSTOMER","CORPORATE_CUSTOMER");
        return core.one("select * from claim_drafts where tenant_id=? and owner_id=? and id=? for update",actor.tenant(),actor.id(),id);
    }
    @GetMapping Result list() {
        var actor=core.actor();
        actor.require("CUSTOMER","CORPORATE_CUSTOMER");
        var rows=core.db.queryForList("select id,policy_id,content,status,updated_at from claim_drafts where tenant_id=? and owner_id=? and status='DRAFT' order by updated_at desc",actor.tenant(),actor.id());
        for(var row:rows)row.put("content",core.open((String)row.get("content")));
        return Result.ok(rows);
    }
    @PostMapping @Transactional public Result create(@Valid @RequestBody Draft data) {
        var actor=core.actor();
        actor.require("CUSTOMER","CORPORATE_CUSTOMER");
        core.one("select id from policies where id=? and tenant_id=? and owner_id=?",data.policyId(),actor.tenant(),actor.id());
        UUID id=UUID.randomUUID();
        core.db.update("insert into claim_drafts(id,tenant_id,owner_id,policy_id,content) values(?,?,?,?,?)",id,actor.tenant(),actor.id(),data.policyId(),core.seal(core.json(data)));
        return Result.ok(Map.of("id",id));
    }
    @PutMapping("/{id}") @Transactional public Result edit(@PathVariable UUID id,@Valid @RequestBody Draft data) {
        var row=draft(id);
        Core.check("DRAFT".equals(row.get("status"))&&data.policyId().equals(row.get("policy_id")),"Draft unavailable for editing");
        core.db.update("update claim_drafts set content=?,updated_at=current_timestamp where tenant_id=? and owner_id=? and id=?",core.seal(core.json(data)),core.actor().tenant(),core.actor().id(),id);
        return Result.ok(id);
    }
    @NeedsPermission("claim.submit") @PostMapping("/{id}/submit") @Transactional public Result submit(@PathVariable UUID id)throws Exception {
        var row=draft(id);
        if(row.get("submitted_claim")!=null)return Result.ok(Map.of("id",row.get("submitted_claim")));
        var claim=core.json.readValue(core.open((String)row.get("content")),Cases.NewClaim.class);
        Core.check(validator.validate(claim).isEmpty(),"Complete the draft before submitting");
        var result=cases.submit(claim,id);
        core.db.update("update claim_drafts set status='SUBMITTED',submitted_claim=? where tenant_id=? and owner_id=? and id=?",((Map<?,?>)result.data()).get("id"),core.actor().tenant(),core.actor().id(),id);
        return result;
    }
}
