package com.factory.system.arrival;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ArrivalRecordRepository extends JpaRepository<ArrivalRecordEntity, UUID> {

    /** 该采购单已登记到货累计（M：累计受控 ≤ 采购量）。 */
    @Query("SELECT COALESCE(SUM(a.quantity), 0) FROM ArrivalRecordEntity a WHERE a.purchaseOrderId = :purchaseOrderId")
    int sumQuantityByPurchaseOrderId(@Param("purchaseOrderId") UUID purchaseOrderId);

    /** R16 时间线：按时间序取该采购单全部到货事件。 */
    List<ArrivalRecordEntity> findByPurchaseOrderIdOrderByArrivedAtAscIdAsc(UUID purchaseOrderId);
}
