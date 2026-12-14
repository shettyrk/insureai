package io.insureai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
@RestController
@RequestMapping("/api/v1")
class Evaluation {
    final Core c;
    final Evidence evidence;
    final Knowledge knowledge;
    final OcrService ocr;
    Evaluation(Core c,Evidence evidence,Knowledge knowledge,OcrService ocr) {
        this.c=c;
        this.evidence=evidence;
        this.knowledge=knowledge;
        this.ocr=ocr;
    }
    @NeedsPermission("product.manage") @PostMapping("/products/{id}/knowledge-pdf") public Result ingest(@PathVariable UUID id,@RequestParam String title,@RequestParam boolean approved,@RequestPart MultipartFile file)throws Exception {
        c.actor().require("TENANT_ADMIN");
        Core.check(approved&&title.length()<=160&&!title.isBlank()&&file.getSize()<=8*1024*1024,"Approved reference and valid title required");
        byte[] bytes=file.getBytes();
        Core.check("application/pdf".equals(Evidence.mime(bytes)),"PDF required");
        evidence.scan(bytes);
        String text=ocr.extract("application/pdf",bytes).value();
        Core.check(!text.isBlank(),"No readable policy text");
        return knowledge.ingest(id,new Knowledge.ApprovedText(title,text,approved));
    }
    record Review(@NotNull @Pattern(regexp="CONFIRMED|CORRECTED|DISMISSED")String outcome,@NotBlank @Size(max=2000)String reason) {
    }
    @PostMapping("/assessments/{id}/review") @Transactional public Result review(@PathVariable UUID id,@Valid @RequestBody Review p) {
        var a=c.actor();
        a.require("CLAIMS_MANAGER","CLAIMS_OFFICER","INSPECTOR","UNDERWRITER");
        var r=c.one("select document_id from ai_assessment_records where tenant_id=? and id=?",a.tenant(),id);
        var document=evidence.document((UUID)r.get("document_id"));
        if (document.get("inspection_id")!=null)a.require("INSPECTOR","UNDERWRITER");
        else a.require("CLAIMS_MANAGER","CLAIMS_OFFICER");
        c.db.update("insert into inspection_findings_review(assessment_id,tenant_id,reviewer,outcome,reason) values(?,?,?,?,?)",id,a.tenant(),a.id(),p.outcome(),c.seal(p.reason()));
        c.audit(id,"ASSESSMENT_REVIEWED",p.reason());
        return Result.ok(id);
    }
    @GetMapping("/ai/usage") Result usage() {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        return Result.ok(c.db.queryForList("select model,prompt_version,count(*) as requests,sum(input_tokens) as input_tokens,sum(output_tokens) as output_tokens from ai_usage_logs where tenant_id=? group by model,prompt_version",a.tenant()));
    }
}
