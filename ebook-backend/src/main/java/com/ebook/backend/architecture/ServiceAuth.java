package com.ebook.backend.architecture;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 库存 RPC 仅接收订单中心的服务凭证，普通用户的 JWT 不授予内部接口权限。 */
@Component
public class ServiceAuth {
    private final byte[] expected;

    public ServiceAuth(@Value("${app.internal.key}") String key) {
        expected = key.getBytes(StandardCharsets.UTF_8);
    }

    public void require(String supplied) {
        if (supplied == null
                || !MessageDigest.isEqual(expected, supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new AccessDeniedException("需要订单中心的服务身份");
        }
    }
}
