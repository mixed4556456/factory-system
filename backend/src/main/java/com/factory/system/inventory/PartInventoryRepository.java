package com.factory.system.inventory;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PartInventoryRepository extends JpaRepository<PartInventoryEntity, UUID> {

    Optional<PartInventoryEntity> findByPartId(UUID partId);

    /** 调整场景按主键行级悲观锁读取（SELECT FOR UPDATE），防并发丢更新（A20）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM PartInventoryEntity i WHERE i.id = :id")
    Optional<PartInventoryEntity> findWithLockById(@Param("id") UUID id);
}
