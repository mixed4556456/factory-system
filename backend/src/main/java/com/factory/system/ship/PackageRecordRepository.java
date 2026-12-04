package com.factory.system.ship;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface PackageRecordRepository extends JpaRepository<PackageRecordEntity, UUID> {

    /** 有效包装累计量（闸门公式第二项）。 */
    @Query("SELECT COALESCE(SUM(p.quantity), 0) FROM PackageRecordEntity p WHERE p.orderId = :orderId")
    int sumQuantityByOrderId(@Param("orderId") UUID orderId);

    /** R16 时间线：按时间序取该订单全部包装事件。 */
    List<PackageRecordEntity> findByOrderIdOrderByPackedAtAscIdAsc(UUID orderId);
}
