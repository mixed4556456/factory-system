package com.factory.system.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLogEntity, UUID> {

    Page<AuditLogEntity> findByOrderByAtDescIdDesc(Pageable pageable);

    Page<AuditLogEntity> findByActorUsernameOrderByAtDescIdDesc(String actorUsername, Pageable pageable);

    Page<AuditLogEntity> findByPathContainingOrderByAtDescIdDesc(String path, Pageable pageable);
}
