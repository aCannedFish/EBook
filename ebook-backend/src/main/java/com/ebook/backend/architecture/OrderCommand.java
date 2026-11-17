package com.ebook.backend.architecture;

import java.util.List;

/** Kafka 与订单中心共用的下单消息。用户身份由书城验证后填入，不从请求体采信。 */
public record OrderCommand(
        String requestId,
        Long userId,
        String username,
        List<Line> items,
        boolean simulateFailure,
        boolean fromCart) {
    public record Line(Long bookId, int qty) {}
}
