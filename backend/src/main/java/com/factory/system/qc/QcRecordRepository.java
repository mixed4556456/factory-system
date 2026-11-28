package com.factory.system.qc;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface QcRecordRepository extends JpaRepository<QcRecordEntity, UUID> {

    /** M：一任务一次质检。 */
    Optional<QcRecordEntity> findByTaskId(UUID taskId);

    /** 决策/录入场景按主键行级悲观锁读取。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT q FROM QcRecordEntity q WHERE q.id = :id")
    Optional<QcRecordEntity> findWithLockById(@Param("id") UUID id);
}
