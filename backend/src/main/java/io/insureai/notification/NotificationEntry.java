package io.insureai.notification;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
@Entity
@Immutable
@Table(name="notifications")
public class NotificationEntry {
    @Id private UUID id;
    @Column(name="tenant_id") private UUID tenantId;
    private UUID recipient;
    private UUID subject;
    private String message;
    @Column(name="created_at") private Instant createdAt;
    protected NotificationEntry() {
    }
    public record View(UUID id,UUID subject,String message,Instant created_at) {
    }
    public View view() {
        return new View(id,subject,message,createdAt);
    }
}
