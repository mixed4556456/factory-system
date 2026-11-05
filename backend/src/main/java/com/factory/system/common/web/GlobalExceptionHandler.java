package com.factory.system.common.web;

import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        String requestId = UUID.randomUUID().toString();
        String detail = ex.getBindingResult().getFieldErrors().isEmpty() ? "请求参数不合法"
                : ex.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", detail, requestId);
    }

    /**
     * 不存在的路径统一返回 404（而不是落进 500 兜底）。
     * 直接访问后端根路径 / 也属此列——后端只提供 /api/v1/** 接口，页面由前端(5173)提供。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException ex) {
        String requestId = UUID.randomUUID().toString();
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "请求的资源不存在", requestId);
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApi(ApiException ex) {
        String requestId = UUID.randomUUID().toString();
        return build(ex.getStatus(), ex.getCode(), ex.getMessage(), requestId);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex, HttpServletRequest request) {
        String requestId = UUID.randomUUID().toString();
        log.error("requestId={} method={} path={} unexpected error",
                requestId, request.getMethod(), request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "服务器内部错误，请稍后重试", requestId);
    }

    private ResponseEntity<Map<String, Object>> build(HttpStatus status, String code, String message,
            String requestId) {
        return ResponseEntity.status(status).body(Map.of(
                "error", Map.of("code", code, "message", message),
                "requestId", requestId));
    }
}
