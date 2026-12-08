package com.factory.system.audit;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * R23 审计查询端点（A30）：仅 ADMIN 只读；系统不提供审计的任何改删入口
 * （无 PATCH/DELETE 路由），普通角色访问统一 403。
 */
@RestController
@RequestMapping("/api/v1/audit-logs")
public class AuditController {

    private final AuditLogRepository auditLogs;

    public AuditController(AuditLogRepository auditLogs) {
        this.auditLogs = auditLogs;
    }

    public record AuditView(UUID id, UUID requestId, String actorUsername, String actorRole,
                            String method, String path, int statusCode, String result, String at) {
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String actor,
                                    @RequestParam(required = false) String path,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size,
                                    HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        int safeSize = Math.min(Math.max(size, 1), 100);
        var pageable = PageRequest.of(Math.max(page, 0), safeSize,
                Sort.by(Sort.Direction.DESC, "at", "id"));
        Page<AuditLogEntity> result;
        if (actor != null && !actor.isBlank()) {
            result = auditLogs.findByActorUsernameOrderByAtDescIdDesc(actor.trim(), pageable);
        } else if (path != null && !path.isBlank()) {
            result = auditLogs.findByPathContainingOrderByAtDescIdDesc(path.trim(), pageable);
        } else {
            result = auditLogs.findByOrderByAtDescIdDesc(pageable);
        }
        return Map.of(
                "logs", result.getContent().stream().map(e -> new AuditView(
                        e.getId(), e.getRequestId(), e.getActorUsername(), e.getActorRole(),
                        e.getMethod(), e.getPath(), e.getStatusCode(), e.getResult(),
                        e.getAt().toString())).toList(),
                "page", result.getNumber(),
                "size", result.getSize(),
                "totalElements", result.getTotalElements(),
                "totalPages", result.getTotalPages());
    }
}
