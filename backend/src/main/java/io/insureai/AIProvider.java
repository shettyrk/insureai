package io.insureai;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
interface AIProvider {
    JsonNode structured(String version,String instruction,Object content)throws Exception;
    boolean available();
    String model();
}
@Service
class CompatibleAI implements AIProvider {
    final Core c;
    final String key,url,model;
    final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    CompatibleAI(Core c,@Value("${AI_API_KEY:}")String key,@Value("${AI_BASE_URL:https://api.openai.com/v1}")String url,@Value("${AI_MODEL:gpt-4o-mini}")String model) {
        this.c=c;
        this.key=key;
        this.url=url;
        this.model=model;
    }
    public boolean available() {
        return !key.isBlank();
    }
    public String model() {
        return model;
    }
    public JsonNode structured(String version,String instruction,Object content)throws Exception {
        if (!available())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"AI provider is unconfigured");
        var payload=Map.of("model",model,"temperature",0,"max_tokens",700,"response_format",Map.of("type","json_object"),"messages",List.of(Map.of("role","system","content",instruction),Map.of("role","user","content",content)));
        var req=HttpRequest.newBuilder(URI.create(url+"/chat/completions")).timeout(Duration.ofSeconds(25)).header("Authorization","Bearer "+key).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(c.json(payload))).build();
        var response=client.send(req,HttpResponse.BodyHandlers.ofString());
        if (response.statusCode()==429||response.statusCode()==503)response=client.send(req,HttpResponse.BodyHandlers.ofString());
        if (response.statusCode()!=200)throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"AI provider failed");
        var json=c.json.readTree(response.body());
        var usage=json.path("usage");
        var a=c.actor();
        c.db.update("insert into ai_usage_logs(id,tenant_id,user_id,model,prompt_version,input_tokens,output_tokens) values(?,?,?,?,?,?,?)",UUID.randomUUID(),a.tenant(),a.id(),model,version,usage.path("prompt_tokens").asInt(),usage.path("completion_tokens").asInt());
        try {
            var result=c.json.readTree(json.at("/choices/0/message/content").asText());
            if (result==null||!result.isObject())throw new IllegalArgumentException();
            return result;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"AI provider returned invalid structured data");
        }
    }
}
