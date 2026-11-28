package com.factory.system.arrival;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ArrivalRecordRepository extends JpaRepository<ArrivalRecordEntity, UUID> {

    /** 该采购单已登记到货累计（M：累计受控 ≤ 采购量）。 */
    @Query("SELECT COALESCE(SUM(a.quantity), 0) FROM ArrivalRecordEntity a WHERE a.purchaseOrderId = :purchaseOrderId")
    int sumQuantityByPurchaseOrderId(@Param("purchaseOrderId") UUID purchaseOrderId);
}
