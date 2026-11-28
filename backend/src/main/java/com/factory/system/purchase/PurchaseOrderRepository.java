package com.factory.system.purchase;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrderEntity, UUID> {

    /** 一订单一采购单（M）：按订单查采购单。 */
    Optional<PurchaseOrderEntity> findByOrderId(UUID orderId);

    /** 到货/生产等场景按主键行级悲观锁读取（SELECT FOR UPDATE）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PurchaseOrderEntity p WHERE p.id = :id")
    Optional<PurchaseOrderEntity> findWithLockById(@Param("id") UUID id);

    @Query("SELECT p FROM PurchaseOrderEntity p WHERE p.purchaseNo LIKE CONCAT(:prefix, '%')")
    Page<PurchaseOrderEntity> searchByPurchaseNoPrefix(@Param("prefix") String prefix, Pageable pageable);
}
