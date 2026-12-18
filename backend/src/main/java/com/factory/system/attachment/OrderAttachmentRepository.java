package com.factory.system.attachment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OrderAttachmentRepository extends JpaRepository<OrderAttachmentEntity, UUID> {

    List<OrderAttachmentEntity> findByOrderIdOrderByCreatedAtDescIdDesc(UUID orderId);
}
