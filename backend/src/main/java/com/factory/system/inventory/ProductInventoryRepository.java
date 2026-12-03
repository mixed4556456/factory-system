package com.factory.system.inventory;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductInventoryRepository extends JpaRepository<ProductInventoryEntity, UUID> {

    Optional<ProductInventoryEntity> findByProductKey(String productKey);

    /** 身份行级悲观锁：首次创建与后续调整并发安全（A20 步骤 5）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM ProductInventoryEntity i WHERE i.productKey = :productKey")
    Optional<ProductInventoryEntity> findWithLockByProductKey(@Param("productKey") String productKey);

    /** 搜索：名称/规格包含（大小写不敏感）。 */
    @Query("SELECT i FROM ProductInventoryEntity i WHERE lower(i.productName) LIKE lower(concat('%', :keyword, '%')) "
            + "OR lower(COALESCE(i.spec, '')) LIKE lower(concat('%', :keyword, '%'))")
    List<ProductInventoryEntity> searchByKeyword(@Param("keyword") String keyword);
}
