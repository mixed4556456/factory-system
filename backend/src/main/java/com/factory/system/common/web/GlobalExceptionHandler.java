package com.factory.system.common.web;

import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 统一错误响应：{"error":{"code":"...","message":"..."},"requestId":"..."}。
 *
 * 规则（docs/api-contract.md）：
 * - 不向客户端返回 SQL、堆栈、文件绝对路径或内部令牌；
 * - 服务端日志保留 requestId 与受控诊断上下文，用于定位问题。
 * - R23：写请求的 requestId 由 AuditFilter 生成并放入请求属性，错误响应复用同一 id，
 *   保证错误体、X-Request-Id 响应头与审计记录三方一致。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                ex.getBindingResult().getFieldErrors().isEmpty() ? "请求参数不合法"
                        : ex.getBindingResult().getFieldErrors().get(0).getDefaultMessage(),
                requestId(request));
    }

    /**
     * 不存在的路径统一返回 404（而不是落进 500 兜底）。
     * 直接访问后端根路径 / 也属此列——后端只提供 /api/v1/** 接口，页面由前端(5173)提供。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException ex,
            HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "请求的资源不存在", requestId(request));
    }

    /** 请求体无法反序列化（如 resourceId 填了非 UUID 字符串）返回 400，而不是落进 500 兜底。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadable(HttpMessageNotReadableException ex,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY",
                "请求体格式不正确（请检查 ID 是否为合法 UUID、数值类型是否正确）", requestId(request));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApi(ApiException ex, HttpServletRequest request) {
        return build(ex.getStatus(), ex.getCode(), ex.getMessage(), requestId(request));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex, HttpServletRequest request) {
        String requestId = requestId(request);
        log.error("requestId={} method={} path={} unexpected error",
                requestId, request.getMethod(), request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "服务器内部错误，请稍后重试", requestId);
    }

    private String requestId(HttpServletRequest request) {
        Object attr = request == null ? null : request.getAttribute("auditRequestId");
        return attr instanceof UUID id ? id.toString() : UUID.randomUUID().toString();
    }

    private ResponseEntity<Map<String, Object>> build(HttpStatus status, String code, String message,
            String requestId) {
        return ResponseEntity.status(status).body(Map.of(
                "error", Map.of("code", code, "message", message),
                "requestId", requestId));
    }
}
