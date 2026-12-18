package com.factory.system.exceptionreport;

import com.factory.system.common.web.ApiException;
import com.factory.system.auth.Actor;
import com.factory.system.auth.AdminUserRepository;
import com.factory.system.master.DepartmentEntity;
import com.factory.system.master.DepartmentRepository;
import com.factory.system.master.EmployeeEntity;
import com.factory.system.master.EmployeeRepository;
import com.factory.system.production.ProductionTaskEntity;
import com.factory.system.production.ProductionTaskRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R22 现场异常上报（A29）：
 * - 上报者必须有员工档案（现场角色），资源必须属于本部门（服务端校验，跨部门 403）；
 * - 异常记录不携带、也不修改任何业务数量（只读引用资源）；
 * - M 支持资源类型：PRODUCTION_TASK；关闭/处理流属 F。
 */
@Service
public class ExceptionReportService {

    /** M 支持的资源类型及其部门归属解析器。 */
    private static final Set<String> SUPPORTED_TYPES = Set.of("PRODUCTION_TASK");

    private final ExceptionReportRepository reports;
    private final com.factory.system.notification.NotificationService notificationService;
    private final EmployeeRepository employees;
    private final ProductionTaskRepository tasks;
    private final DepartmentRepository departments;
    private final AdminUserRepository users;

    public ExceptionReportService(ExceptionReportRepository reports,
                                  EmployeeRepository employees,
                                  ProductionTaskRepository tasks,
                                  DepartmentRepository departments,
                                  AdminUserRepository users,
                                  com.factory.system.notification.NotificationService notificationService) {
        this.reports = reports;
        this.employees = employees;
        this.tasks = tasks;
        this.departments = departments;
        this.users = users;
        this.notificationService = notificationService;
    }

    public record CreateRequest(String resourceType, UUID resourceId, String description) {
    }

    public record ExceptionView(UUID id, UUID reportedBy, String reportedByUsername, UUID departmentId,
                                String departmentName, String resourceType, UUID resourceId,
                                String description, String status, String createdAt,
                                String adminReply, String adminReplyByUsername, String adminReplyAt) {
    }

    public Map<String, Object> create(CreateRequest req, Actor actor) {
        if (req.resourceType() == null || !SUPPORTED_TYPES.contains(req.resourceType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_RESOURCE_TYPE",
                    "M 仅支持上报类型：PRODUCTION_TASK");
        }
        if (req.description() == null || req.description().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "问题描述必填");
        }
        if (req.description().length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "问题描述不能超过 500 字");
        }
        EmployeeEntity emp = employees.findByAdminUserId(actor.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "NO_EMPLOYEE_PROFILE",
                        "上报需员工档案（现场角色）"));
        if (!emp.isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EMPLOYEE_INACTIVE", "员工已停用");
        }

        UUID resourceDept = switch (req.resourceType()) {
            case "PRODUCTION_TASK" -> tasks.findById(req.resourceId())
                    .map(ProductionTaskEntity::getDepartmentId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "资源不存在"));
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_RESOURCE_TYPE",
                    "M 仅支持上报类型：PRODUCTION_TASK");
        };
        if (!resourceDept.equals(emp.getDepartmentId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CROSS_DEPARTMENT_RESOURCE",
                    "只能上报本部门资源");
        }

        ExceptionReportEntity e = new ExceptionReportEntity();
        e.setId(UUID.randomUUID());
        e.setReportedBy(actor.userId());
        e.setDepartmentId(emp.getDepartmentId());
        e.setResourceType(req.resourceType());
        e.setResourceId(req.resourceId());
        e.setDescription(req.description().trim());
        e.setStatus("OPEN");
        e.setCreatedAt(OffsetDateTime.now());
        ExceptionReportEntity saved = reports.save(e);
        // R20：异常上报通知 ADMIN + 本部门 PRODUCTION（A02 部门收敛；重放同键去重）
        String deptName = departments.findById(saved.getDepartmentId())
                .map(DepartmentEntity::getName).orElse("—");
        notificationService.emitScoped("EXCEPTION_REPORTED", "EXCEPTION_REPORTED:" + saved.getId(),
                "生产任务异常上报（" + deptName + " · " + actor.username() + "）：" + saved.getDescription(),
                saved.getDepartmentId());
        return Map.of("exceptionReport", toView(saved));
    }

    /** 现场角色看本部门；ADMIN 看全部。 */
    public Map<String, Object> list(Actor actor) {
        List<ExceptionReportEntity> list;
        if ("ADMIN".equals(actor.role())) {
            list = reports.findByOrderByCreatedAtDescIdDesc(org.springframework.data.domain.PageRequest.of(0, 100));
        } else {
            UUID dept = employees.findByAdminUserId(actor.userId())
                    .map(EmployeeEntity::getDepartmentId)
                    .orElse(null);
            if (dept == null) {
                list = List.of();
            } else {
                list = reports.findByDepartmentIdOrderByCreatedAtDescIdDesc(dept,
                        org.springframework.data.domain.PageRequest.of(0, 100));
            }
        }
        return Map.of("exceptionReports", list.stream().map(this::toView).toList());
    }

    /** R22-S 处理流（2026-12-19）：管理员已阅并回复建议 → CLOSED，落处理人/时间。 */
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> reply(UUID id, String reply, Actor actor) {
        if (reply == null || reply.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "回复内容必填");
        }
        if (reply.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "回复不能超过 500 字");
        }
        ExceptionReportEntity e = reports.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "异常上报不存在"));
        if ("CLOSED".equals(e.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "EXCEPTION_ALREADY_CLOSED", "该异常已处理，不能重复回复");
        }
        e.setStatus("CLOSED");
        e.setAdminReply(reply.trim());
        e.setAdminReplyBy(actor.userId());
        e.setAdminReplyAt(OffsetDateTime.now());
        ExceptionReportEntity saved = reports.save(e);
        // R20：异常处理进度通知 ADMIN + 本部门 PRODUCTION（A02 部门收敛；同键去重）
        String deptName = departments.findById(saved.getDepartmentId())
                .map(DepartmentEntity::getName).orElse("—");
        notificationService.emitScoped("EXCEPTION_REPLIED", "EXCEPTION_REPLIED:" + saved.getId(),
                "异常已处理（" + deptName + " · " + actor.username() + "）：" + saved.getAdminReply(),
                saved.getDepartmentId());
        return Map.of("exceptionReport", toView(saved));
    }

    private ExceptionView toView(ExceptionReportEntity e) {
        String deptName = departments.findById(e.getDepartmentId())
                .map(DepartmentEntity::getName).orElse("—");
        String username = users.findById(e.getReportedBy())
                .map(u -> u.getUsername()).orElse("—");
        String replyUsername = e.getAdminReplyBy() == null ? null
                : users.findById(e.getAdminReplyBy()).map(u -> u.getUsername()).orElse("—");
        return new ExceptionView(e.getId(), e.getReportedBy(), username, e.getDepartmentId(), deptName,
                e.getResourceType(), e.getResourceId(), e.getDescription(), e.getStatus(),
                e.getCreatedAt().toString(),
                e.getAdminReply(), replyUsername,
                e.getAdminReplyAt() == null ? null : e.getAdminReplyAt().toString());
    }
}
