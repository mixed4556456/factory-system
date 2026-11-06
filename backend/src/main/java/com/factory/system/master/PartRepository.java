package com.factory.system.master;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PartRepository extends JpaRepository<PartEntity, UUID> {
    Optional<PartEntity> findByPartNo(String partNo);
}
