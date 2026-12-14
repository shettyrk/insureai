package io.insureai;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
@RestController
@RequestMapping("/api/v1")
class CaseSummary {
    final Core c;
    final Cases cases;
    CaseSummary(Core c,Cases cases) {
        this.c=c;
        this.cases=cases;
    }
    record Filing(@NotBlank @Size(max=120) @Pattern(regexp="[^\\p{Cntrl}]+") String reference,
                  @NotNull @PastOrPresent LocalDate filedOn) {}

    @PutMapping("/claims/{id}/filing-acknowledgement")
    @Transactional public Result recordFiling(@PathVariable UUID id,@Valid @RequestBody Filing input) {
        var actor=c.actor();
        actor.require("CUSTOMER","CORPORATE_CUSTOMER");
        var claim=cases.claim(id,true);
        var policy=c.one("select external_ref from policies where tenant_id=? and id=?",actor.tenant(),claim.get("policy_id"));
        Core.check(policy.get("external_ref")!=null,"Select a case linked to an external insurer");
        Core.check(!input.filedOn().isBefore(((java.sql.Date)claim.get("incident_date")).toLocalDate()),"Filing date precedes the incident");
        var filing=new Filing(input.reference().strip(),input.filedOn());
        String value=c.json(filing);
        var previous=(String)claim.get("filing_acknowledgement");
        if(previous==null || !c.open(previous).equals(value)) {
            c.db.update("update claims set filing_acknowledgement=?,updated_at=current_timestamp where id=? and tenant_id=? and owner_id=?",
                c.seal(value),id,actor.tenant(),actor.id());
            c.audit(id,"CUSTOMER_REPORTED_FILING",previous==null?"Recorded":"Corrected");
        }
        return Result.ok(filing);
    }

    @GetMapping("/claims/{id}/summary") Result summary(@PathVariable UUID id)throws Exception {
        var a=c.actor();
        var claim=cases.claim(id,false);
        var policy=c.one("select snapshot,quote from policies where tenant_id=? and id=?",a.tenant(),claim.get("policy_id"));
        var response=new LinkedHashMap<String,Object>();
        response.put("claimId",id);
        response.put("claimType",claim.get("kind"));
        response.put("policyName",c.snapshot(policy).path("name").asText());
        response.put("description",c.open((String)claim.get("details")));
        response.put("status",claim.get("status"));
        response.put("incidentDate",claim.get("incident_date"));
        response.put("claimedAmount",claim.get("amount"));
        response.put("policyVersion",c.json.readTree((String)policy.get("snapshot")).get("id"));
        var missing=Servicing.missing(c,id,(UUID)claim.get("policy_id"));
        response.put("missingDocuments",missing);
        var snapshot=c.snapshot(policy);
        if(snapshot.has("insurer")) {
            if(claim.get("filing_acknowledgement") instanceof String sealed)
                response.put("customerReportedFiling",c.json.readTree(c.open(sealed)));
            response.put("deadlines",FilingDeadlines.view(FilingDeadlines.compute(snapshot,claim.get("kind").toString(),
                ((java.sql.Date)claim.get("incident_date")).toLocalDate(),claim.get("filing_acknowledgement")!=null,
                missing.isEmpty(),LocalDate.now(java.time.ZoneOffset.UTC))));
            response.put("insurer",snapshot.path("insurer"));
            response.put("filingInstructions",snapshot.path("claimInstructions"));
            response.put("requiredDocuments",Servicing.insurerChecklist(snapshot,claim.get("kind").toString()));
            response.put("documentCheck","Checklist matches uploaded labels. The insurer reviews document contents and decides the claim.");
        }
        response.put("policyTerms",c.json.readTree((String)policy.get("snapshot")).get("terms"));
        response.put("applicableEndorsements",Servicing.endorsements(c,(UUID)claim.get("policy_id"),claim.get("incident_date")));
        if(a.customer()) {
            var uploads=c.db.queryForList("""
                select d.id,d.label,(select e.protected_result from ai_assessment_records e
                  where e.tenant_id=d.tenant_id and e.document_id=d.id order by e.created_at desc,e.id desc limit 1) as protected_result
                from documents d where d.tenant_id=? and d.claim_id=? order by d.created_at,d.id
                """,a.tenant(),id);
            for(var upload:uploads) {
                var assessment=(String)upload.remove("protected_result");
                String state="Received for review";
                if(assessment!=null) {
                    var parsed=c.json.readTree(c.open(assessment));
                    state=parsed.path("unreadable").asBoolean(false)?"Text could not be read. Check the original and upload a clearer copy if needed.":"Processed for reviewer assessment";
                }
                upload.put("review",state);
            }
            response.put("uploads",uploads);
        } else {
            var evidence=c.db.queryForList("select e.id,e.document_id,e.protected_result from ai_assessment_records e join documents d on d.id=e.document_id and d.tenant_id=e.tenant_id where d.tenant_id=? and d.claim_id=? order by e.created_at",a.tenant(),id);
            var checks=new ArrayList<Map<String,Object>>();
            var invoices=new HashSet<String>();
            var checked=new HashSet<Object>();
            for (var e:evidence) {
                var result=c.json.readTree(c.open((String)e.remove("protected_result")));
                e.put("extraction",result);
                if (!checked.add(e.get("document_id")))continue;
                var fields=result.path("fields");
                String number=fields.path("Invoice Number").asText("").strip().toLowerCase(Locale.ROOT);
                if (!number.isEmpty()&&!invoices.add(number))checks.add(flag(e,"Repeated invoice number"));
                try {
                    var amount=new BigDecimal(fields.path("Total Amount").asText().replace(",",""));
                    if (amount.compareTo((BigDecimal)claim.get("amount"))>0)checks.add(flag(e,"Invoice total exceeds claimed amount"));
                } catch (NumberFormatException ignored) {
                }
                try {
                    if (LocalDate.parse(fields.path("Discharge Date").asText()).isBefore(LocalDate.parse(fields.path("Admission Date").asText())))checks.add(flag(e,"Discharge predates admission"));
                } catch (java.time.format.DateTimeParseException ignored) {
                }
            }
            response.put("documentAssessments",evidence);
            response.put("reviewIndicators",checks);
        }
        return Result.ok(response);
    }
    @GetMapping(value="/claims/{id}/preparation-summary",produces="text/plain")
    @Transactional public ResponseEntity<byte[]> preparationSummary(@PathVariable UUID id)throws Exception {
        c.actor().require("CUSTOMER","CORPORATE_CUSTOMER");
        var data=c.json.valueToTree(summary(id).data());
        var lines=new ArrayList<String>();
        Collections.addAll(lines,"InsureAI claim preparation summary","Workspace case "+id,
            "Prepared "+java.time.Instant.now(),"","Policy: "+data.path("policyName").asText(),
            "Policy version: "+data.path("policyVersion").asText(),"Case type: "+data.path("claimType").asText(),
            "Workspace status: "+data.path("status").asText(),"Incident date: "+data.path("incidentDate").asText(),
            "Amount reported (INR): "+data.path("claimedAmount").asText(),"","Policyholder account of the incident",
            data.path("description").asText());
        if(data.has("insurer"))Collections.addAll(lines,"","Filing instructions from "+data.path("insurer").asText(),
            data.path("filingInstructions").asText(),"File through the insurer’s channel and retain its acknowledgement.");
        if(!data.path("deadlines").isEmpty()) {
            Collections.addAll(lines,"","Insurer deadlines (counted from the incident date)");
            for(var d:data.path("deadlines"))lines.add("- "+d.path("label").asText()+" by "+d.path("dueOn").asText()+": "
                +FilingDeadlines.describe(FilingDeadlines.Status.valueOf(d.path("status").asText()),d.path("daysRemaining").asLong()));
        }
        if(data.has("customerReportedFiling")) {
            var filing=data.path("customerReportedFiling");
            Collections.addAll(lines,"","Customer-reported filing acknowledgement",
                "Filed on: "+filing.path("filedOn").asText(),"Insurer reference: "+filing.path("reference").asText());
        }
        Collections.addAll(lines,"","Uploaded evidence");
        if(data.path("uploads").isEmpty())lines.add("No uploads recorded.");
        for(var upload:data.path("uploads"))lines.add("- "+upload.path("label").asText()+" ("+upload.path("id").asText()+"): "+upload.path("review").asText());
        Collections.addAll(lines,"","Outstanding document labels");
        if(data.path("missingDocuments").isEmpty())lines.add("No outstanding labels on the recorded checklist.");
        for(var label:data.path("missingDocuments"))lines.add("- "+label.asText());
        Collections.addAll(lines,"","The checklist records uploaded labels. Your insurer reviews the documents and determines the claim.");
        c.audit(id,"CLAIM_PREPARATION_EXPORTED","");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(new MediaType("text","plain",StandardCharsets.UTF_8))
            .header("Content-Disposition","attachment; filename=claim-preparation-"+id+".txt")
            .body((String.join("\n",lines)+"\n").getBytes(StandardCharsets.UTF_8));
    }
    Map<String,Object> flag(Map<String,Object> evidence,String reason) {
        return Map.of("document",evidence.get("document_id"),"indicator",reason,"action","Verify against the original evidence");
    }
}
