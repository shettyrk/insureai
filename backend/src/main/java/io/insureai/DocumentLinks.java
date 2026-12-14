package io.insureai;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jwt.*;
import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1")
class DocumentLinks {
    final Evidence evidence;
    final Identity identity;
    final Core c;
    DocumentLinks(Evidence evidence,Identity identity,Core c) {
        this.evidence=evidence;
        this.identity=identity;
        this.c=c;
    }
    @PostMapping("/documents/{id}/link") Result link(@PathVariable UUID id)throws Exception {
        var a=c.actor();
        evidence.document(id);
        Instant expiry=Instant.now().plusSeconds(60);
        var claims=new JWTClaimsSet.Builder().issuer("insureai-document-link").audience("private-evidence").subject(id.toString()).claim("sid",a.session().toString()).expirationTime(Date.from(expiry)).build();
        var jwt=new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),claims);
        identity.sign(jwt);
        c.audit(id,"DOCUMENT_LINK_CREATED","");
        return Result.ok(Map.of("url","/api/v1/downloads/"+id+"?grant="+jwt.serialize(),"expiresAt",expiry));
    }
    @GetMapping("/downloads/{id}") ResponseEntity<byte[]> signed(@PathVariable UUID id,@RequestParam String grant)throws Exception {
        UUID sid;
        try {
            var jwt=SignedJWT.parse(grant);
            var claims=jwt.getJWTClaimsSet();
            if (!identity.verifySignature(jwt)||!"insureai-document-link".equals(claims.getIssuer())||!claims.getAudience().contains("private-evidence")||!id.toString().equals(claims.getSubject())||!claims.getExpirationTime().after(new Date()))throw Identity.denied();
            sid=UUID.fromString(claims.getStringClaim("sid"));
        } catch (Exception ex) {
            throw Identity.denied();
        }
        var rows=c.db.queryForList("select u.id,u.display_name,u.tenant_id,u.role from refresh_tokens r join users u on u.id=r.user_id join tenants t on t.id=u.tenant_id where r.id=? and r.revoked=false and r.expires_at>current_timestamp and u.active=true and t.active=true",sid);
        if (rows.isEmpty())throw Identity.denied();
        var user=rows.getFirst();
        var a=new Actor((UUID)user.get("id"),(UUID)user.get("tenant_id"),(String)user.get("role"),(String)user.get("display_name"),sid);
        var original=SecurityContextHolder.getContext();
        var scoped=SecurityContextHolder.createEmptyContext();
        scoped.setAuthentication(new UsernamePasswordAuthenticationToken(a,null,List.of()));
        SecurityContextHolder.setContext(scoped);
        try {
            return evidence.download(id);
        } finally {
            SecurityContextHolder.setContext(original);
        }
    }
    @GetMapping("/documents/{id}/assessments") Result assessments(@PathVariable UUID id) {
        var a=c.actor();
        a.require("INSPECTOR","UNDERWRITER","CLAIMS_MANAGER","CLAIMS_OFFICER");
        evidence.document(id);
        var rows=c.db.queryForList("select r.id,r.protected_result,r.created_at,v.outcome,v.reason from ai_assessment_records r left join inspection_findings_review v on v.assessment_id=r.id and v.tenant_id=r.tenant_id where r.tenant_id=? and document_id=? order by r.created_at desc",a.tenant(),id);
        for (var row:rows) {
            row.put("findings",c.open((String)row.remove("protected_result")));
            if (row.get("reason")!=null)row.put("reason",c.open((String)row.get("reason")));
        }
        return Result.ok(rows);
    }
}
