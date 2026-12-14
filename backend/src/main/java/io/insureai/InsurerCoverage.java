package io.insureai;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/coverage")
class InsurerCoverage {
    record Link(@NotBlank @Pattern(regexp="[a-z0-9-]{1,40}") String insurer,
                @NotBlank @Size(max=120) String policyNumber, @NotBlank @Size(max=512) String consentCode) {}
    record Verified(@NotBlank @Size(max=254) String holderEmail, @NotBlank String policyNumber,
                    @NotBlank @Size(max=100) String version, @NotBlank @Size(max=160) String name,
                    @NotNull @Pattern(regexp="MOTOR|HEALTH") String vertical, @NotNull LocalDate from,
                    @NotNull LocalDate until, @NotBlank @Size(max=16000) String terms,
                    @NotNull @Size(max=40) List<@NotBlank @Pattern(regexp="[A-Za-z0-9 _-]{1,90}") String> requiredDocuments,
                    @NotBlank @Size(max=2000) String claimInstructions,
                    @Size(max=3) Map<@Pattern(regexp="MOTOR|CASHLESS|REIMBURSEMENT") String,@NotNull @Size(max=40) List<@NotBlank @Pattern(regexp="[A-Za-z0-9 _-]{1,90}") String>> documentsByClaimType,
                    @Size(max=3) Map<@Pattern(regexp="MOTOR|CASHLESS|REIMBURSEMENT") String,@NotNull @Valid FilingWindow> filingWindows) {}
    /** Calendar days after the incident by which the carrier expects notification and complete documents. */
    record FilingWindow(@Min(0) @Max(365) Integer notifyWithinDays,@Min(0) @Max(365) Integer documentsWithinDays) {}
    private final Core core;
    private final Environment env;
    private final InsurerPartner partner;
    private final CoverageStore store;
    private final Validator validator;
    InsurerCoverage(Core core,Environment env,InsurerPartner partner,CoverageStore store,Validator validator) {
        this.core=core; this.env=env; this.partner=partner; this.store=store; this.validator=validator;
    }
    List<String> insurers(Actor actor) {
        actor.require("CUSTOMER","CORPORATE_CUSTOMER");
        return Arrays.stream(env.getProperty("insureai.partners."+actor.tenant()+".insurers","").split(","))
            .map(String::strip).filter(s->s.matches("[a-z0-9-]{1,40}")).distinct().toList();
    }
    @GetMapping("/insurers") Result insurers() { return Result.ok(insurers(core.actor())); }
    @PostMapping("/link") Result link(@Valid @RequestBody Link request) {
        var a=core.actor();
        Core.check(insurers(a).contains(request.insurer()),"Insurer connection unavailable");
        var user=core.one("select email,verified from users where id=? and tenant_id=?",a.id(),a.tenant());
        Core.check(Boolean.TRUE.equals(user.get("verified")),"Verify your InsureAI email before linking coverage");
        String prefix="insureai.partners."+a.tenant()+"."+request.insurer()+".";
        var data=partner.fetch(env.getProperty(prefix+"url"),env.getProperty(prefix+"token"),request);
        Core.check(data!=null && validator.validate(data).isEmpty() && !data.until().isBefore(data.from())
            && request.policyNumber().equals(data.policyNumber()) && data.holderEmail().equalsIgnoreCase((String)user.get("email")),
            "Insurer could not confirm this policy for your account");
        return Result.ok(Map.of("id",store.save(a,request,data)));
    }
}

@Service
class InsurerPartner {
    private final ObjectMapper mapper;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    InsurerPartner(ObjectMapper mapper) { this.mapper=mapper; }
    InsurerCoverage.Verified fetch(String url,String token,InsurerCoverage.Link link) {
        if(url==null || token==null || token.isBlank() || !url.startsWith("https://"))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Insurer connection unavailable");
        try {
            var body=mapper.writeValueAsString(Map.of("policyNumber",link.policyNumber(),"consentCode",link.consentCode()));
            var req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("Authorization","Bearer "+token).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var res=client.send(req,HttpResponse.BodyHandlers.ofString());
            if(res.statusCode()!=200 || res.body().length()>65536)throw new java.io.IOException();
            return mapper.readValue(res.body(),InsurerCoverage.Verified.class);
        } catch (Exception ex) {
            if(ex instanceof InterruptedException)Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Insurer lookup unsuccessful");
        }
    }
}

@Service
class CoverageStore {
    private final Core c;
    CoverageStore(Core c) { this.c=c; }
    @Transactional public UUID save(Actor a,InsurerCoverage.Link link,InsurerCoverage.Verified data) {
        // Serialize concurrent imports for this policyholder before checking the version.
        c.one("select id from users where id=? and tenant_id=? for update",a.id(),a.tenant());
        String key=Core.digest(c.json(List.of(link.insurer(),data.policyNumber(),data.version())).getBytes(StandardCharsets.UTF_8));
        var existing=c.db.queryForList("select id from policies where tenant_id=? and owner_id=? and external_ref=?",UUID.class,a.tenant(),a.id(),key);
        if(!existing.isEmpty())return existing.getFirst();
        var id=UUID.randomUUID();
        var snapshot=Map.of("id",data.version(),"name",data.name(),"terms",data.terms(),"insurer",link.insurer(),
            "claimInstructions",data.claimInstructions(),"requiredDocuments",data.requiredDocuments(),
            "documentsByClaimType",data.documentsByClaimType()==null?Map.of():data.documentsByClaimType(),
            "filingWindows",data.filingWindows()==null?Map.of():data.filingWindows());
        c.db.update("insert into policies(id,tenant_id,owner_id,status,quote,snapshot,effective_from,effective_until,external_ref,external_vertical) values(?,?,?,'LINKED','{}',?,?,?,?,?)",
            id,a.tenant(),a.id(),c.json(snapshot),data.from(),data.until(),key,data.vertical());
        c.audit(id,"INSURER_COVERAGE_LINKED",link.insurer());
        return id;
    }
}
