package com.factory.system.notification;

import com.factory.system.auth.AdminUserEntity;
import com.factory.system.auth.AdminUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R20 通知（A27）：关键业务事件落库（接收人/已读）；事件重放不重复。
 *
 * 事件集合（M 自设计）与接收角色：
 *   QC_PASS            → ADMIN + LOGISTICS（质检放行后物流可安排包装发货）
 *   ORDER_COMPLETED    → ADMIN（订单发货足量完成）
 *   EXCEPTION_REPORTED → ADMIN（现场异常上报待处理）
 *
 * 去重：dedup_key（事件类型+资源 id）+ 接收人唯一约束；事件重放（同键重复 emit）静默忽略，
 * 同事务与业务记录一起提交。
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    /**
     * 事件类型 → 接收角色集合（M 清单，见 api-contract.md 接口卡：通知）。
     * 2026-12-19：异常信息与进度同步到 ADMIN + PRODUCTION（上报与处理进度）。
     */
    private static final Map<String, Set<String>> EVENT_ROLES = Map.of(
            "QC_PASS", Set.of("ADMIN", "LOGISTICS"),
            "ORDER_COMPLETED", Set.of("ADMIN"),
            "EXCEPTION_REPORTED", Set.of("ADMIN", "PRODUCTION"),
            "EXCEPTION_REPLIED", Set.of("ADMIN", "PRODUCTION")
    );

    private final NotificationRepository notifications;
    private final AdminUserRepository users;
    private final com.factory.system.master.EmployeeRepository employees;

    public NotificationService(NotificationRepository notifications, AdminUserRepository users,
                               com.factory.system.master.EmployeeRepository employees) {
        this.notifications = notifications;
        this.users = users;
        this.employees = employees;
    }

    /**
     * 发出事件通知（与业务同事务调用；重放同 dedupKey 静默忽略，不重复落库）。
     * 使用 REQUIRES_NEW 会让通知先于业务提交落库，业务回滚产生孤儿通知；
     * 这里默认跟随调用方事务（无事务时独立提交）。
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public void emit(String eventType, String dedupKey, String message) {
        emitScoped(eventType, dedupKey, message, null);
    }

    /**
     * 部门收敛版（A02 对象级：现场角色只看本部门）。deptId 非空时：
     * ADMIN 照常全员接收；其余角色（如 PRODUCTION）仅限拥有该部门员工档案的用户，
     * 防止一部看到二部的异常信息（跨部门信息泄露）。
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public void emitScoped(String eventType, String dedupKey, String message, java.util.UUID deptId) {
        Set<String> roles = EVENT_ROLES.get(eventType);
        if (roles == null || roles.isEmpty()) {
            log.warn("未知通知事件类型: {}", eventType);
            return;
        }
        List<AdminUserEntity> candidates = users.findByRoleInAndActiveTrue(roles);
        List<AdminUserEntity> recipients = candidates.stream()
                .filter(u -> {
                    if (deptId == null || "ADMIN".equals(u.getRole())) {
                        return true;
                    }
                    return employees.findByAdminUserId(u.getId())
                            .map(emp -> deptId.equals(emp.getDepartmentId()))
                            .orElse(false);
                })
                .toList();
        for (AdminUserEntity recipient : recipients) {
            NotificationEntity e = new NotificationEntity();
            e.setId(UUID.randomUUID());
            e.setEventType(eventType);
            e.setDedupKey(dedupKey);
            e.setRecipientUserId(recipient.getId());
            e.setMessage(message);
            e.setReadFlag(false);
            e.setCreatedAt(OffsetDateTime.now());
            // 事件重放（同 dedup_key + 同接收人已存在）→ 跳过，不重复通知；
            // 先查后插避免约束异常污染当前业务事务；并发竞态由 uk_notification_dedup 兜底
            if (notifications.existsByDedupKeyAndRecipientUserId(dedupKey, recipient.getId())) {
                log.debug("通知去重（重放忽略）: {} -> {}", dedupKey, recipient.getUsername());
                continue;
            }
            notifications.save(e);
        }
    }
}
