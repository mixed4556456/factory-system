package com.factory.system.exceptionreport;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExceptionReportRepository extends JpaRepository<ExceptionReportEntity, UUID> {

    List<ExceptionReportEntity> findByDepartmentIdOrderByCreatedAtDescIdDesc(UUID departmentId, Pageable pageable);

    List<ExceptionReportEntity> findByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
