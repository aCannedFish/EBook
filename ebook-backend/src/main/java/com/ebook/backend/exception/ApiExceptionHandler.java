package com.ebook.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;

/** 全局 REST 异常处理器（Spring MVC {@link RestControllerAdvice}）。 */
@RestControllerAdvice
public class ApiExceptionHandler {

    /** 将详情的 Sentinel 拒绝异常映射为 HTTP 429，并返回 Retry-After 响应头提示一秒后重试。 */
    @ExceptionHandler(com.ebook.backend.architecture.BookLimiter.Limited.class)
    public ResponseEntity<Map<String, Object>> handleRateLimit(RuntimeException error) {
        return ResponseEntity.status(429)
                .header("Retry-After", "1")
                .body(Map.of("status", 429, "message", error.getMessage()));
    }

    /** 将分页范围、路径参数等方法级校验错误作为 400 返回。 */
    @ExceptionHandler({
        jakarta.validation.ConstraintViolationException.class,
        org.springframework.web.method.annotation.HandlerMethodValidationException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<Map<String, Object>> handleParameters(Exception error) {
        return ResponseEntity.badRequest().body(Map.of("status", 400, "message", "请求参数不符合接口约束"));
    }

    /**
     * 处理业务参数或规则类错误。
     *
     * @param ex 异常，message 将返回给前端
     * @return HTTP 400 + JSON body
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("message", ex.getMessage());
        return ResponseEntity.badRequest().body(body);
    }

    /**
     * 处理资源不存在。
     *
     * @param ex 异常
     * @return HTTP 404 + JSON body
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(ResourceNotFoundException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    /**
     * 处理 {@code @Valid} 请求体验证失败。
     *
     * @param ex 绑定校验异常
     * @return HTTP 400 + 第一个字段错误信息
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(
            MethodArgumentNotValidException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put(
                "message",
                ex.getBindingResult().getFieldError() != null
                        ? ex.getBindingResult().getFieldError().getDefaultMessage()
                        : "validation failed");
        return ResponseEntity.badRequest().body(body);
    }
}
