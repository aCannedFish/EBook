package com.ebook.orders;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 内部订单 RPC 要求服务凭证，健康检查保持公开，便于启停脚本检查就绪状态。 */
@Component
public class InternalAuthFilter extends OncePerRequestFilter {
    private final byte[] expected;

    /** 将配置的服务凭证编码为字节，用于校验内部调用。 */
    public InternalAuthFilter(@Value("${app.internal.key}") String key) {
        expected = key.getBytes(StandardCharsets.UTF_8);
    }

    /** 对 /internal/ 路径检查服务请求头，凭证错误时返回 403，健康检查可直接通过。 */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader("X-EBook-Service-Key");
        if (request.getRequestURI().startsWith("/internal/")
                && (key == null
                        || !MessageDigest.isEqual(
                                expected, key.getBytes(StandardCharsets.UTF_8)))) {
            response.sendError(403, "需要书城服务身份");
            return;
        }
        chain.doFilter(request, response);
    }
}
