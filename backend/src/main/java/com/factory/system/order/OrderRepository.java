package com.factory.system.order;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    /** 包装/发货闸门场景按主键行级悲观锁读取，防并发超量。 */
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.id = :id")
    Optional<OrderEntity> findWithLockById(@Param("id") UUID id);

    Page<OrderEntity> findByStatus(String status, Pageable pageable);

    /** 关键词检索：展示号精确或前缀匹配（M 检索口径；组合过滤属 F）。 */
    @Query("select o from OrderEntity o where upper(o.orderNo) like upper(concat(:keyword, '%'))")
    Page<OrderEntity> searchByOrderNoPrefix(@Param("keyword") String keyword, Pageable pageable);

    Page<OrderEntity> findByCustomerId(UUID customerId, Pageable pageable);
}
