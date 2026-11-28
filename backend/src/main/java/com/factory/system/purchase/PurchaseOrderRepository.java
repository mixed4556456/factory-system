package com.factory.system.purchase;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrderEntity, UUID> {

    /** 一订单一采购单（M）：按订单查采购单。 */
    Optional<PurchaseOrderEntity> findByOrderId(UUID orderId);

    @Query("SELECT p FROM PurchaseOrderEntity p WHERE p.purchaseNo LIKE CONCAT(:prefix, '%')")
    Page<PurchaseOrderEntity> searchByPurchaseNoPrefix(@Param("prefix") String prefix, Pageable pageable);
}
