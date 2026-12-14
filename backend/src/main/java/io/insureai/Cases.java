package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1")
class Cases {
    final Core c;
    final PermissionGuard guard;
    final Workflow workflow;
    Cases(Core c,PermissionGuard guard,Workflow workflow) {
        this.c=c;
        this.guard=guard;
        this.workflow=workflow;
    }
    static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,"Record unavailable");
    }
    Map<String,Object> inspection(UUID id) {
        var a=c.actor();
        var i=c.one("select i.*,p.owner_id from inspections i join policies p on p.id=i.policy_id where i.tenant_id=? and i.id=?",a.tenant(),id);
        if (a.customer()) {
            if (!a.id().equals(i.get("owner_id")))throw unavailable();
        } else if (a.is("INSPECTOR")) {
            if (!a.id().equals(i.get("assignee")))throw unavailable();
        } else a.require("UNDERWRITER","TENANT_ADMIN");
        return i;
    }
    @GetMapping("/inspections") Result inspections() {
        var a=c.actor();
        String q="select i.id,i.policy_id,i.status,i.assignee from inspections i join policies p on p.id=i.policy_id where i.tenant_id=?";
        if (a.customer())return Result.ok(c.db.queryForList(q+" and p.owner_id=?",a.tenant(),a.id()));
        if (a.is("INSPECTOR"))return Result.ok(c.db.queryForList(q+" and i.assignee=?",a.tenant(),a.id()));
        a.require("UNDERWRITER","TENANT_ADMIN");
        return Result.ok(c.db.queryForList(q,a.tenant()));
    }
    void staff(UUID id,String... roles) {
        var u=c.one("select role from users where tenant_id=? and id=? and active=true",c.actor().tenant(),id);
        Core.check(Arrays.asList(roles).contains(u.get("role")),"Invalid assignment");
    }
    @NeedsPermission("inspection.assign") @PostMapping("/inspections/{id}/assign") @Transactional public Result assignInspection(@PathVariable UUID id,@RequestParam UUID employee) {
        var a=c.actor();
        a.require("UNDERWRITER","TENANT_ADMIN");
        staff(employee,"INSPECTOR");
        Core.check(c.db.update("update inspections set assignee=?,status='ASSIGNED' where id=? and tenant_id=? and status in ('OPEN','ASSIGNED')",employee,id,a.tenant())==1,"Inspection unavailable");
        c.notify(id,employee,"Inspection assigned");
        c.audit(id,"INSPECTION_ASSIGNED",employee.toString());
        return Result.ok(id);
    }
    @NeedsPermission("inspection.report") @PostMapping("/inspections/{id}/report") @Transactional public Result report(@PathVariable UUID id,@Valid @RequestBody Catalog.Reason report) {
        var a=c.actor();
        a.require("INSPECTOR");
        var i=inspection(id);
        var views=c.db.queryForList("select distinct label from documents where tenant_id=? and inspection_id=?",String.class,a.tenant(),id);
        long pending=c.db.queryForObject("select count(*) from ai_assessment_records r join documents d on d.id=r.document_id and d.tenant_id=r.tenant_id where d.tenant_id=? and d.inspection_id=? and not exists(select 1 from inspection_findings_review v where v.assessment_id=r.id and v.tenant_id=r.tenant_id)",Long.class,a.tenant(),id);
        Core.check(pending==0,"Review outstanding AI findings before signing the inspection");
        Core.check(views.containsAll(List.of("FRONT","REAR","LEFT","RIGHT","DASHBOARD")),"Five vehicle views required");
        Core.check(c.db.update("update inspections set report=?,status='COMPLETE' where tenant_id=? and id=? and assignee=? and status='ASSIGNED'",c.seal(report.reason()),a.tenant(),id,a.id())==1,"Inspection unavailable");
        c.db.update("update policies set status='UNDER_REVIEW' where tenant_id=? and id=? and status='INSPECTION_PENDING'",a.tenant(),i.get("policy_id"));
        c.audit(id,"INSPECTION_COMPLETED",report.reason());
        c.notify(id,(UUID)i.get("owner_id"),"Inspection completed");
        return Result.ok(id);
    }
    @GetMapping("/inspections/{id}") Result inspectionDetails(@PathVariable UUID id) {
        var i=inspection(id);
        if (i.get("report")!=null)i.put("report",c.open((String)i.get("report")));
        return Result.ok(i);
    }
    record NewClaim(@NotNull UUID policyId,@NotNull @Pattern(regexp="MOTOR|CASHLESS|REIMBURSEMENT") String kind,@NotNull @PastOrPresent LocalDate incidentDate,@NotBlank @Size(max=6000) String description,@NotNull @Positive @Digits(integer=12,fraction=2) BigDecimal amount) {
    }
    @NeedsPermission("claim.submit") @PostMapping("/claims") @Transactional public Result submit(@Valid @RequestBody NewClaim n,@RequestHeader(value="Idempotency-Key",required=false) UUID key) {
        var a=c.actor();
        a.require("CUSTOMER","CORPORATE_CUSTOMER");
        var receipt=RequestReceipt.forBody(c,"CLAIM",key,n);
        var previous=receipt.previous();
        if (previous!=null)return Result.ok(Map.of("id",previous));
        var p=c.one("select p.*,coalesce(p.external_vertical,v.vertical) vertical from policies p left join product_versions v on v.id=p.product_id where p.tenant_id=? and p.id=? and p.owner_id=?",a.tenant(),n.policyId(),a.id());
        Core.check(List.of("ACTIVE","CANCELLED","LINKED").contains(p.get("status"))&&n.kind().equals("MOTOR")=="MOTOR".equals(p.get("vertical")),"Policy type or status invalid");
        Core.check(!n.incidentDate().isBefore(((Date)p.get("effective_from")).toLocalDate())&&!n.incidentDate().isAfter(((Date)p.get("effective_until")).toLocalDate()),"Incident outside coverage period");
        UUID id=UUID.randomUUID();
        c.db.update("insert into claims(id,tenant_id,policy_id,owner_id,kind,status,incident_date,details,amount) values(?,?,?,?,?,'SUBMITTED',?,?,?)",id,a.tenant(),n.policyId(),a.id(),n.kind(),n.incidentDate(),c.seal(n.description()),n.amount());
        c.db.update("update claims set due_at=? where tenant_id=? and id=?",workflow.due(),a.tenant(),id);
        receipt.record(id);
        c.audit(id,"CLAIM_SUBMITTED","");
        c.notify(id,a.id(),"LINKED".equals(p.get("status"))?"Assistance case opened. Follow the insurer instructions to file your claim.":"Claim submitted");
        return Result.ok(Map.of("id",id));
    }
    Map<String,Object> claim(UUID id,boolean lock) {
        var a=c.actor();
        var row=c.one("select * from claims where tenant_id=? and id=?"+(lock?" for update":""),a.tenant(),id);
        if (a.customer()) {
            if (!a.id().equals(row.get("owner_id")))throw unavailable();
        } else if (a.is("CLAIMS_OFFICER","FRAUD_INVESTIGATOR")) {
            if (!a.id().equals(row.get("assignee")))throw unavailable();
        } else a.require("CLAIMS_MANAGER","FINANCE_OFFICER","TENANT_ADMIN");
        return row;
    }
    @GetMapping("/claims") Result claims() {
        var a=c.actor();
        String q="select id,policy_id,kind,status,amount,created_at,assignee from claims where tenant_id=?";
        if (a.customer())return Result.ok(c.db.queryForList(q+" and owner_id=? order by created_at desc",a.tenant(),a.id()));
        if (a.is("CLAIMS_OFFICER","FRAUD_INVESTIGATOR"))return Result.ok(c.db.queryForList(q+" and assignee=? order by created_at desc",a.tenant(),a.id()));
        a.require("CLAIMS_MANAGER","FINANCE_OFFICER","TENANT_ADMIN");
        return Result.ok(c.db.queryForList(q+" order by created_at desc",a.tenant()));
    }
    @GetMapping("/claims/{id}") Result detail(@PathVariable UUID id) {
        var row=claim(id,false);
        row.remove("filing_acknowledgement");
        row.put("details",c.open((String)row.get("details")));
        row.put("policy",c.one("select snapshot from policies where tenant_id=? and id=?",c.actor().tenant(),row.get("policy_id")).get("snapshot"));
        return Result.ok(row);
    }
    @NeedsPermission("claim.assign") @PostMapping("/claims/{id}/assign") @Transactional public Result assign(@PathVariable UUID id,@RequestParam UUID employee) {
        var a=c.actor();
        a.require("CLAIMS_MANAGER");
        claim(id,true);
        staff(employee,"CLAIMS_OFFICER","FRAUD_INVESTIGATOR");
        c.db.update("update claims set assignee=? where id=? and tenant_id=?",employee,id,a.tenant());
        c.audit(id,"CLAIM_ASSIGNED",employee.toString());
        c.notify(id,employee,"Claim assigned");
        return Result.ok(id);
    }
    static final Map<String,List<String>> EDGES=Map.ofEntries(
    Map.entry("SUBMITTED",List.of("DOCUMENT_VERIFICATION")),Map.entry("DOCUMENT_VERIFICATION",List.of("DOCUMENTS_REQUIRED","UNDER_REVIEW","INSPECTION_PENDING")),
    Map.entry("INSPECTION_PENDING",List.of("UNDER_REVIEW")),Map.entry("DOCUMENTS_REQUIRED",List.of("DOCUMENT_VERIFICATION")),Map.entry("ADDITIONAL_INFORMATION_REQUIRED",List.of("DOCUMENT_VERIFICATION")),
    Map.entry("UNDER_REVIEW",List.of("APPROVED","PARTIALLY_APPROVED","REJECTED","ADDITIONAL_INFORMATION_REQUIRED","INVESTIGATION_PENDING")),
    Map.entry("INVESTIGATION_PENDING",List.of("UNDER_REVIEW")),Map.entry("APPROVED",List.of("SETTLEMENT_PENDING")),Map.entry("PARTIALLY_APPROVED",List.of("SETTLEMENT_PENDING")),
    Map.entry("SETTLEMENT_PENDING",List.of("SETTLED")),Map.entry("SETTLED",List.of("CLOSED")),Map.entry("REJECTED",List.of("CLOSED")));
    record Transition(@NotBlank String status,@NotBlank @Size(max=2000) String reason,@Positive @Digits(integer=12,fraction=2) BigDecimal approvedAmount) {
    }
    @PostMapping("/claims/{id}/transition") @Transactional public Result transition(@PathVariable UUID id,@Valid @RequestBody Transition move) {
        var a=c.actor();
        var row=claim(id,true);
        String from=(String)row.get("status"),to=move.status();
        if (List.of("APPROVED","PARTIALLY_APPROVED","REJECTED","CLOSED").contains(to)) {
            a.require("CLAIMS_MANAGER");
            guard.check("claim.decide");
        } else if (List.of("SETTLED","SETTLEMENT_PENDING").contains(to)) {
            a.require("FINANCE_OFFICER");
            guard.check("claim.settle");
        } else if (from.equals("INVESTIGATION_PENDING"))a.require("FRAUD_INVESTIGATOR","CLAIMS_MANAGER");
        else if (!a.customer()||!List.of("DOCUMENTS_REQUIRED","ADDITIONAL_INFORMATION_REQUIRED").contains(from))a.require("CLAIMS_OFFICER","CLAIMS_MANAGER");
        Core.check(EDGES.getOrDefault(from,List.of()).contains(to),"Transition unavailable from current state");
        if(List.of("APPROVED","PARTIALLY_APPROVED","REJECTED","SETTLEMENT_PENDING","SETTLED").contains(to)) {
            var policy=c.one("select external_ref from policies where id=? and tenant_id=?",row.get("policy_id"),a.tenant());
            Core.check(policy.get("external_ref")==null,"The linked insurer handles claim decisions and settlement");
        }
        workflow.permit(from,to,move.approvedAmount());
        BigDecimal approved=(BigDecimal)row.get("approved_amount");
        if (List.of("APPROVED","PARTIALLY_APPROVED").contains(to)) {
            approved=move.approvedAmount();
            var amount=(BigDecimal)row.get("amount");
            Core.check(approved!=null&&(to.equals("APPROVED")?approved.compareTo(amount)==0:approved.compareTo(amount)<0),"Decision amount inconsistent with claim");
            Core.check(Servicing.missing(c,id,(UUID)row.get("policy_id")).isEmpty(),"Required evidence is missing");
            var coverage=c.one("select quote from policies where id=? and tenant_id=?",row.get("policy_id"),a.tenant());
            try {
                Core.check(approved.compareTo(c.json.readTree((String)coverage.get("quote")).at("/risk/insuredValue").decimalValue())<=0,"Decision exceeds insured value");
            } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                throw new IllegalStateException(ex);
            }
            long evidence=c.db.queryForObject("select count(*) from documents where claim_id=? and tenant_id=?",Long.class,id,a.tenant());
            Core.check(evidence>0,"Verify supporting evidence before approval");
        }
        c.db.update("update claims set status=?,approved_amount=?,updated_at=current_timestamp where tenant_id=? and id=?",to,approved,a.tenant(),id);
        c.db.update("insert into claim_history(id,tenant_id,claim_id,actor,from_status,to_status,reason,approved_amount) values(?,?,?,?,?,?,?,?)",UUID.randomUUID(),a.tenant(),id,a.id(),from,to,c.seal(move.reason()),approved);
        c.db.update("update claims set due_at=? where tenant_id=? and id=?",workflow.due(),a.tenant(),id);
        c.audit(id,to,move.reason());
        c.notify(id,(UUID)row.get("owner_id"),"Claim status: "+to);
        return Result.ok(to);
    }
}
