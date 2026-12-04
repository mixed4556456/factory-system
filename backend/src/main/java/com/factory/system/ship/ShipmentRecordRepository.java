package com.factory.system.ship;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ShipmentRecordRepository extends JpaRepository<ShipmentRecordEntity, UUID> {

    /** 有效发货累计量（闸门公式第二项与应交剩余口径）。 */
    @Query("SELECT COALESCE(SUM(s.quantity), 0) FROM ShipmentRecordEntity s WHERE s.orderId = :orderId")
    int sumQuantityByOrderId(@Param("orderId") UUID orderId);

    /** R16 时间线：按时间序取该订单全部发货事件。 */
    List<ShipmentRecordEntity> findByOrderIdOrderByShippedAtAscIdAsc(UUID orderId);
}
