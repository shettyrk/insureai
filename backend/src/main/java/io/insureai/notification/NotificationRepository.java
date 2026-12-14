package io.insureai.notification;

import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;
public interface NotificationRepository extends Repository<NotificationEntry,UUID> {
    List<NotificationEntry> findByTenantIdAndRecipientOrderByCreatedAtDescIdDesc(UUID tenantId,UUID recipient,Pageable page);
}
