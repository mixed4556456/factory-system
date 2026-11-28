package com.factory.system.production;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ProductionTaskRepository extends JpaRepository<ProductionTaskEntity, UUID> {

    /** M：一订单一生产任务。 */
    Optional<ProductionTaskEntity> findByOrderId(UUID orderId);

    /** 反馈场景按主键行级悲观锁读取（SELECT FOR UPDATE），防并发超量。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM ProductionTaskEntity t WHERE t.id = :id")
    Optional<ProductionTaskEntity> findWithLockById(@Param("id") UUID id);
}
