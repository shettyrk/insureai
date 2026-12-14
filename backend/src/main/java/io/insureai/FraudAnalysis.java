package io.insureai;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
/** Port for a future model adapter. Inputs contain case features and evidence references only. */
interface FraudModel {
    record Features(long claimCount,int duplicatedFiles,int repeatedInvoices,BigDecimal amount) {
    }
    record Rules(@Min(1) @Max(1000)int frequencyLimit,@Min(1) @Max(3650)int lookbackDays,@Min(0) @Max(100)int duplicateWeight,@Min(0) @Max(100)int frequencyWeight,@Positive BigDecimal amountThreshold) {
    }
    int score(Features features,Rules rules);
}
@Service
class RuleFraudModel implements FraudModel {
    public int score(Features f,Rules r) {
        long duplicated=(long)(f.duplicatedFiles()+f.repeatedInvoices())*r.duplicateWeight();
        int frequency=f.claimCount()>=r.frequencyLimit()?r.frequencyWeight():0;
        int highAmount=r.amountThreshold()!=null&&f.amount().compareTo(r.amountThreshold())>0?r.frequencyWeight():0;
        return (int)Math.min(100,duplicated+frequency+highAmount);
    }
}
@RestController
@RequestMapping("/api/v1")
class FraudAnalysis {
    final Core c;
    final Cases cases;
    final FraudModel model;
    FraudAnalysis(Core c,Cases cases,FraudModel model) {
        this.c=c;
        this.cases=cases;
        this.model=model;
    }
    FraudModel.Rules rules() {
        var a=c.actor();
        var rows=c.db.queryForList("select * from fraud_rules where tenant_id=?",a.tenant());
        if (rows.isEmpty())return new FraudModel.Rules(3,90,25,25,null);
        var r=rows.getFirst();
        return new FraudModel.Rules((int)r.get("frequency_limit"),(int)r.get("lookback_days"),(int)r.get("duplicate_weight"),(int)r.get("frequency_weight"),(BigDecimal)r.get("amount_threshold"));
    }
    @PutMapping("/fraud-rules") @Transactional public Result configure(@Valid @RequestBody FraudModel.Rules r) {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        c.one("select id from tenants where id=? for update",a.tenant());
        c.db.update("delete from fraud_rules where tenant_id=?",a.tenant());
        c.db.update("insert into fraud_rules values(?,?,?,?,?,?)",a.tenant(),r.frequencyLimit(),r.lookbackDays(),r.duplicateWeight(),r.frequencyWeight(),r.amountThreshold());
        c.audit(a.tenant(),"FRAUD_RULES_UPDATED","");
        return Result.ok(r);
    }
    @NeedsPermission("fraud.review") @GetMapping("/claims/{id}/fraud") Result fraud(@PathVariable UUID id) {
        var a=c.actor();
        a.require("CLAIMS_MANAGER","CLAIMS_OFFICER","FRAUD_INVESTIGATOR");
        var row=cases.claim(id,false);
        var r=rules();
        var duplicates=c.db.queryForList("select distinct d.id,d.label from documents d join documents other on other.tenant_id=d.tenant_id and other.digest=d.digest and other.id<>d.id where d.tenant_id=? and d.claim_id=?",a.tenant(),id);
        var repeated=c.db.queryForList("select distinct d.document_id from invoice_fingerprints d join invoice_fingerprints prior on prior.tenant_id=d.tenant_id and prior.fingerprint=d.fingerprint and prior.document_id<>d.document_id where d.tenant_id=? and d.claim_id=?",UUID.class,a.tenant(),id);
        LocalDate incident=((java.sql.Date)row.get("incident_date")).toLocalDate();
        long count=c.db.queryForObject("select count(*) from claims where tenant_id=? and owner_id=? and incident_date between ? and ?",Long.class,a.tenant(),row.get("owner_id"),incident.minusDays(r.lookbackDays()-1L),incident);
        var features=new FraudModel.Features(count,duplicates.size(),repeated.size(),(BigDecimal)row.get("amount"));
        int score=model.score(features,r);
        return Result.ok(Map.of("duplicateEvidence",duplicates,"repeatedInvoices",repeated,"claimsInWindow",count,"lookbackDays",r.lookbackDays(),"reviewScore",score,"review",score>0?"Review cited evidence, time window and configured thresholds.":"No configured indicator triggered.","rules",r));
    }
}
