package com.factory.system.order;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    Page<OrderEntity> findByStatus(String status, Pageable pageable);

    /** 关键词检索：展示号精确或前缀匹配（M 检索口径；组合过滤属 F）。 */
    @Query("select o from OrderEntity o where upper(o.orderNo) like upper(concat(:keyword, '%'))")
    Page<OrderEntity> searchByOrderNoPrefix(@Param("keyword") String keyword, Pageable pageable);

    Page<OrderEntity> findByCustomerId(UUID customerId, Pageable pageable);
}
