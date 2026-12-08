package com.factory.system.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;

public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {

    List<NotificationEntity> findTop50ByRecipientUserIdOrderByCreatedAtDescIdDesc(UUID recipientUserId);

    long countByRecipientUserIdAndReadFlagFalse(UUID recipientUserId);

    boolean existsByDedupKeyAndRecipientUserId(String dedupKey, UUID recipientUserId);
}
