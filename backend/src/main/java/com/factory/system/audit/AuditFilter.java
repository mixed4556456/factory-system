package com.factory.system.audit;

import com.factory.system.auth.Actor;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * R23 审计过滤器（A30）：统一记录所有关键写操作（POST/PUT/DELETE/PATCH /api/v1/**）。
 *
 * - requestId 由本过滤器生成（写入响应头 X-Request-Id 与请求属性，错误响应复用同一 id）；
 * - 主体来自服务端会话（SessionAuthFilter 之后运行）；资源=path；结果=SUCCESS/ERROR（状态码判定）；
 * - 审计写失败不阻塞业务请求（仅记日志）；审计本身无改删入口（A30）。
 */
public class AuditFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuditFilter.class);
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "DELETE", "PATCH");

    public static final String REQUEST_ID_ATTRIBUTE = "auditRequestId";

    private final AuditLogRepository auditLogs;

    public AuditFilter(AuditLogRepository auditLogs) {
        this.auditLogs = auditLogs;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !WRITE_METHODS.contains(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        UUID requestId = UUID.randomUUID();
        request.setAttribute(REQUEST_ID_ATTRIBUTE, requestId);
        response.setHeader("X-Request-Id", requestId.toString());

        try {
            chain.doFilter(request, response);
        } finally {
            record(request, response, requestId);
        }
    }

    private void record(HttpServletRequest request, HttpServletResponse response, UUID requestId) {
        try {
            var session = request.getSession(false);
            var actor = session == null ? null : session.getAttribute("actor");

            AuditLogEntity e = new AuditLogEntity();
            e.setId(UUID.randomUUID());
            e.setRequestId(requestId);
            if (actor instanceof Actor a) {
                e.setActorUserId(a.userId());
                e.setActorUsername(a.username());
                e.setActorRole(a.role());
            }
            e.setMethod(request.getMethod());
            e.setPath(request.getRequestURI());
            e.setStatusCode(response.getStatus());
            e.setResult(response.getStatus() < 400 ? "SUCCESS" : "ERROR");
            e.setAt(OffsetDateTime.now());
            auditLogs.save(e);
        } catch (Exception ex) {
            log.warn("审计写入失败（不阻塞业务）: {}", ex.getMessage());
        }
    }
}
