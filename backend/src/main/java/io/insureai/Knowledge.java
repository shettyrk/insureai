package io.insureai;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1")
class Knowledge {
    final Core c;
    final Catalog catalog;
    final String key,url,model;
    final boolean vectors;
    Knowledge(Core c,Catalog catalog,@Value("${AI_API_KEY:}")String key,@Value("${AI_BASE_URL:https://api.openai.com/v1}")String url,@Value("${EMBEDDING_MODEL:text-embedding-3-small}")String model,@Value("${VECTOR_SEARCH:false}")boolean vectors) {
        this.c=c;
        this.catalog=catalog;
        this.key=key;
        this.url=url;
        this.model=model;
        this.vectors=vectors;
    }
    record ApprovedText(@NotBlank @Size(max=160) String title,@NotBlank @Size(max=60000) String text,@AssertTrue boolean approved) {
    }
    @NeedsPermission("product.manage") @PostMapping("/products/{id}/knowledge") @Transactional public Result ingest(@PathVariable UUID id,@Valid @RequestBody ApprovedText text)throws Exception {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        Core.check("DRAFT".equals(catalog.product(id).get("status")),"Attach approved text before publication");
        UUID document=UUID.randomUUID();
        c.db.update("insert into ai_knowledge_documents(id,tenant_id,product_id,title,digest,approved_by) values(?,?,?,?,?,?)",document,a.tenant(),id,text.title(),Core.digest(text.text().getBytes(StandardCharsets.UTF_8)),a.id());
        int ordinal=0;
        for (String paragraph:text.text().split("\\R+")) {
            for (int pos=0;pos<paragraph.length();pos+=1000) {
                String chunk=paragraph.substring(pos,Math.min(paragraph.length(),pos+1000)).strip();
                if (chunk.isEmpty())continue;
                UUID cid=UUID.randomUUID();
                c.db.update("insert into ai_document_chunks(id,tenant_id,document_id,ordinal,body) values(?,?,?,?,?)",cid,a.tenant(),document,++ordinal,chunk);
                if (vectors&&enabled())c.db.update("update ai_document_chunks set embedding=cast(? as vector) where id=? and tenant_id=?",embed(chunk),cid,a.tenant());
            }
        }
        c.audit(document,"KNOWLEDGE_APPROVED",text.title());
        return Result.ok(Map.of("id",document,"chunks",ordinal));
    }
    boolean enabled() {
        return c.db.queryForObject("select count(*) from tenant_settings where tenant_id=? and ai_enabled=true",Long.class,c.actor().tenant())>0;
    }
    String embed(String input)throws Exception {
        if (key.isBlank())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Embedding provider unavailable");
        var req=HttpRequest.newBuilder(URI.create(url+"/embeddings")).timeout(Duration.ofSeconds(20)).header("Content-Type","application/json").header("Authorization","Bearer "+key).POST(HttpRequest.BodyPublishers.ofString(c.json(Map.of("input",input,"model",model,"dimensions",1536)))).build();
        var res=HttpClient.newHttpClient().send(req,HttpResponse.BodyHandlers.ofString());
        if (res.statusCode()!=200)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Embedding provider unavailable");
        JsonNode vector=c.json.readTree(res.body()).at("/data/0/embedding");
        Core.check(vector.isArray()&&vector.size()==1536,"Unexpected embedding dimension");
        for (var n:vector)Core.check(n.isNumber()&&Double.isFinite(n.asDouble()),"Invalid embedding");
        return vector.toString();
    }
    List<Map<String,Object>> sources(UUID product,String question,boolean consent)throws Exception {
        String q="select ch.id as chunk_id,d.id as document_id,d.title,ch.ordinal,ch.body from ai_document_chunks ch join ai_knowledge_documents d on d.id=ch.document_id and d.tenant_id=ch.tenant_id where d.tenant_id=? and d.product_id=?";
        if (vectors&&consent&&enabled())return c.db.queryForList(q+" and embedding is not null order by embedding <=> cast(? as vector) limit 6",c.actor().tenant(),product,embed(question));
        var words=Arrays.stream(question.toLowerCase(Locale.ROOT).split("\\W+")).filter(w->w.length()>3).distinct().toList();
        return c.db.queryForList(q+" order by d.id,ch.ordinal",c.actor().tenant(),product).stream().filter(r->words.stream().anyMatch(r.get("body").toString().toLowerCase(Locale.ROOT)::contains)).limit(6).toList();
    }
}
