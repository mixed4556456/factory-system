package com.factory.system.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IdempotencyRequestRepository extends JpaRepository<IdempotencyRequestEntity, UUID> {

    Optional<IdempotencyRequestEntity> findByActorIdAndOperationAndIdemKey(
            UUID actorId, String operation, String idemKey);
}
