package io.insureai;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolationException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
record Actor(UUID id, UUID tenant, String role, String name, UUID session) {
    boolean is(String... roles) {
        return Arrays.asList(roles).contains(role);
    }
    boolean customer() {
        return is("CUSTOMER","CORPORATE_CUSTOMER");
    }
    void require(String... roles) {
        if (!is(roles)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Insufficient permission");
    }
}
record Result(boolean success,String message,Object data,Instant timestamp,UUID requestId) {
    static Result ok(Object data) {
        return new Result(true,"OK",data,Instant.now(),RequestTrace.current());
    }
}
@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Result> problem(ResponseStatusException e) {
        return error(e.getStatusCode(),e.getReason());
    }
    @ExceptionHandler( {
        IllegalArgumentException.class,MethodArgumentNotValidException.class,ConstraintViolationException.class,org.springframework.http.converter.HttpMessageNotReadableException.class
    })
    ResponseEntity<Result> invalid(Exception e) {
        return error(HttpStatus.BAD_REQUEST,"Check the submitted fields");
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Result> conflict() {
        return error(HttpStatus.CONFLICT,"Record conflicts with existing data");
    }
    private ResponseEntity<Result> error(HttpStatusCode code,String message) {
        return ResponseEntity.status(code).body(new Result(false,message,null,Instant.now(),RequestTrace.current()));
    }
}
@Service
class Core {
    @Value("${INSURER_SALES_ENABLED:false}") private boolean salesEnabled;
    void requireSales() {
        if(!salesEnabled)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This workspace provides claim assistance");
    }
    final JdbcTemplate db;
    final ObjectMapper json;
    private final LiveUpdates live;
    private final byte[] key;
    private final SecureRandom random=new SecureRandom();
    Core(JdbcTemplate db,ObjectMapper json,LiveUpdates live,@Value("${DATA_KEY}") String secret) {
        this.db=db;
        this.json=json;
        this.live=live;
        key=Base64.getDecoder().decode(secret);
        if (key.length!=32)throw new IllegalArgumentException("DATA_KEY requires 32 bytes");
    }
    Actor actor() {
        return (Actor)SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }
    Map<String,Object> one(String sql,Object... args) {
        try {
            return db.queryForMap(sql,args);
        } catch (EmptyResultDataAccessException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Record unavailable");
        }
    }
    String json(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid data");
        }
    }
    com.fasterxml.jackson.databind.JsonNode snapshot(Map<String,Object> policy) {
        try { return json.readTree((String)policy.get("snapshot")); }
        catch(java.io.IOException ex) { throw new IllegalStateException("Invalid stored policy",ex); }
    }
    String seal(String value) {
        return Base64.getEncoder().encodeToString(crypt(true,value.getBytes(StandardCharsets.UTF_8)));
    }
    String open(String value) {
        return new String(crypt(false,Base64.getDecoder().decode(value)),StandardCharsets.UTF_8);
    }
    private byte[] crypt(boolean encrypt,byte[] input) {
        try {
            byte[] iv=encrypt?new byte[12]:Arrays.copyOf(input,12);
            if (encrypt)random.nextBytes(iv);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(encrypt?1:2,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
            if (!encrypt)return c.doFinal(input,12,input.length-12);
            byte[] body=c.doFinal(input);
            byte[] output=Arrays.copyOf(iv,12+body.length);
            System.arraycopy(body,0,output,12,body.length);
            return output;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Protected record unavailable",e);
        }
    }
    static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
    void audit(UUID id,String event,String reason) {
        var a=actor();
        db.update("insert into system_events(id,tenant_id,subject,kind) values(?,?,?,?)",UUID.randomUUID(),a.tenant(),id,event);
        db.update("insert into audit_logs(id,tenant_id,actor,subject,action,reason) values(?,?,?,?,?,?)",UUID.randomUUID(),a.tenant(),a.id(),id,event,seal(reason));
    }
    void notify(UUID id,UUID recipient,String message) {
        notifyFor(actor().tenant(),id,recipient,message);
    }
    void notifyFor(UUID tenant,UUID id,UUID recipient,String message) {
        UUID notification=UUID.randomUUID();
        db.update("insert into notifications(id,tenant_id,recipient,subject,message) values(?,?,?,?,?)",notification,tenant,recipient,id,message);
        var prefs=db.queryForList("select email_enabled,sms_enabled from notification_preferences where tenant_id=? and user_id=?",tenant,recipient);
        if (!prefs.isEmpty())for (String channel:List.of("EMAIL","SMS")) {
            if (Boolean.TRUE.equals(prefs.getFirst().get(channel.toLowerCase(Locale.ROOT)+"_enabled")))db.update("insert into notification_deliveries(id,notification_id,tenant_id,recipient,channel) values(?,?,?,?,?)",UUID.randomUUID(),notification,tenant,recipient,channel);
        }
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                public void afterCommit() {
                    live.signal(recipient);
                }
            });
        } else live.signal(recipient);
    }
    static void check(boolean ok,String reason) {
        if (!ok)throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,reason);
    }
}
