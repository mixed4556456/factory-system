package com.factory.system.master;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface EmployeeRepository extends JpaRepository<EmployeeEntity, UUID> {

    /** 会话主体 → 员工档案（生产角色部门归属的唯一来源）。 */
    Optional<EmployeeEntity> findByAdminUserId(UUID adminUserId);

    /** 按部门取全部员工档案（R20 异常通知按部门收敛用）。 */
    java.util.List<EmployeeEntity> findByDepartmentId(UUID departmentId);
}
