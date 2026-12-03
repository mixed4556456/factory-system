package com.factory.system.master;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PartRepository extends JpaRepository<PartEntity, UUID> {
    Optional<PartEntity> findByPartNo(String partNo);

    /** 库存搜索（R13）：名称/规格包含（大小写不敏感）。 */
    @Query("SELECT p FROM PartEntity p WHERE lower(p.name) LIKE lower(concat('%', :keyword, '%')) "
            + "OR lower(COALESCE(p.spec, '')) LIKE lower(concat('%', :keyword, '%'))")
    List<PartEntity> searchByKeyword(@Param("keyword") String keyword);
}
