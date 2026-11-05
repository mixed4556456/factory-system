package com.factory.system.common.web;

import org.springframework.http.HttpStatus;

/**
 * 业务异常：携带 HTTP 状态与稳定错误码，由 GlobalExceptionHandler 统一转为
 * {"error":{"code","message"},"requestId"} 格式。message 面向用户，不包含内部细节。
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
