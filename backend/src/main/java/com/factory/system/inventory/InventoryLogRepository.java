package com.factory.system.inventory;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface InventoryLogRepository extends JpaRepository<InventoryLogEntity, UUID> {

    Page<InventoryLogEntity> findByInventoryTypeAndInventoryId(String inventoryType, UUID inventoryId, Pageable pageable);

    /** 搜索联查：按配件名称/规格（配件库存流水）或成品名称/规格（成品库存流水）模糊匹配。 */
    @Query("SELECT l FROM InventoryLogEntity l WHERE "
            + "(l.inventoryType = 'PART' AND l.partId IN (SELECT p.id FROM com.factory.system.master.PartEntity p "
            + "WHERE lower(p.name) LIKE lower(concat('%', :keyword, '%')) OR lower(COALESCE(p.spec, '')) LIKE lower(concat('%', :keyword, '%')))) "
            + "OR (l.inventoryType = 'PRODUCT' AND l.productKey IN (SELECT i.productKey FROM ProductInventoryEntity i "
            + "WHERE lower(i.productName) LIKE lower(concat('%', :keyword, '%')) OR lower(COALESCE(i.spec, '')) LIKE lower(concat('%', :keyword, '%'))))")
    Page<InventoryLogEntity> searchLogs(@Param("keyword") String keyword, Pageable pageable);
}
