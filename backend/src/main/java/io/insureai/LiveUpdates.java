package io.insureai;

import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
@RestController
@RequestMapping("/api/v1")
class NotificationTickets {
    final Core c;
    NotificationTickets(Core c) {
        this.c=c;
    }
    @PostMapping("/notifications/ticket") Result ticket() {
        byte[] bytes=new byte[32];
        new SecureRandom().nextBytes(bytes);
        String ticket=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        c.db.update("insert into notification_tickets values(?,?,?)",Core.digest(ticket.getBytes(StandardCharsets.UTF_8)),c.actor().session(),java.sql.Timestamp.from(Instant.now().plusSeconds(20)));
        return Result.ok(ticket);
    }
}
@Component
class LiveUpdates extends TextWebSocketHandler implements HandshakeInterceptor {
    final JdbcTemplate db;
    final Map<String,WebSocketSession> sockets=new ConcurrentHashMap<>();
    LiveUpdates(JdbcTemplate db) {
        this.db=db;
    }
    @Override @Transactional public boolean beforeHandshake(ServerHttpRequest request,ServerHttpResponse response,WebSocketHandler handler,Map<String,Object> attrs) {
        String token=request.getHeaders().getFirst("Sec-WebSocket-Protocol");
        if (token==null||!token.matches("[A-Za-z0-9_-]{43}"))return false;
        String digest=Core.digest(token.getBytes(StandardCharsets.UTF_8));
        var rows=db.queryForList("select session_id from notification_tickets where digest=? and expires_at>current_timestamp",UUID.class,digest);
        if (rows.isEmpty()||db.update("delete from notification_tickets where digest=?",digest)!=1)return false;
        var users=users(rows.getFirst());
        if (users.isEmpty())return false;
        response.getHeaders().set("Sec-WebSocket-Protocol",token);
        attrs.put("session",rows.getFirst());
        attrs.put("recipient",users.getFirst());
        return true;
    }
    List<UUID> users(UUID session) {
        return db.queryForList("select u.id from refresh_tokens r join users u on u.id=r.user_id join tenants t on t.id=u.tenant_id where r.id=? and r.revoked=false and r.expires_at>current_timestamp and u.active=true and t.active=true",UUID.class,session);
    }
    @Override public void afterHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler handler,Exception ex) {
    }
    @Override public void afterConnectionEstablished(WebSocketSession s) {
        sockets.put(s.getId(),s);
    }
    @Override public void afterConnectionClosed(WebSocketSession s,CloseStatus status) {
        sockets.remove(s.getId());
    }
    void signal(UUID recipient) {
        for (var s:sockets.values())if (recipient.equals(s.getAttributes().get("recipient"))) {
            try {
                if (users((UUID)s.getAttributes().get("session")).isEmpty()) {
                    s.close();
                    continue;
                }
                synchronized (s) {
                    s.sendMessage(new TextMessage("refresh"));
                }
            } catch (Exception ex) {
                sockets.remove(s.getId());
            }
        }
    }
}
@Configuration
@EnableWebSocket
class SocketRoutes implements WebSocketConfigurer {
    final LiveUpdates updates;
    SocketRoutes(LiveUpdates updates) {
        this.updates=updates;
    }
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(updates,"/ws/notifications").addInterceptors(updates);
    }
}
