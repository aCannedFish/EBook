package com.ebook.backend.architecture;

import com.ebook.backend.dto.OrderResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/** 书城与订单中心之间的 HTTP RPC，服务凭证随内部请求发送，不进入 Kafka 订单消息。 */
@Component
@Profile("!test")
public class OrderCenterClient {
    private final RestClient http;

    /** 根据订单中心地址创建 HTTP 客户端，统一附加内部服务凭证。 */
    public OrderCenterClient(
            @Value("${app.orders.url}") String url, @Value("${app.internal.key}") String key) {
        http = RestClient.builder().baseUrl(url).defaultHeader("X-EBook-Service-Key", key).build();
    }

    /** 向订单中心 POST 下单命令，将响应反序列化为书城订单 DTO。 */
    public OrderResponse place(OrderCommand command) {
        return http.post()
                .uri("/internal/orders")
                .body(command)
                .retrieve()
                .body(OrderResponse.class);
    }

    /** 向订单中心查询订单列表，提供 userId 时将其编码为查询参数。 */
    public List<OrderResponse> list(Long userId) {
        return http.get()
                .uri(
                        builder -> {
                            builder.path("/internal/orders");
                            if (userId != null) {
                                builder.queryParam("userId", userId);
                            }
                            return builder.build();
                        })
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }

    /** 通过 PATCH 传递订单号、所属用户及新状态，返回更新后的订单。 */
    public OrderResponse update(Long userId, String orderNo, String status) {
        return http.patch()
                .uri(
                        builder ->
                                builder.path("/internal/orders/{id}")
                                        .queryParam("userId", userId)
                                        .queryParam("status", status)
                                        .build(orderNo))
                .retrieve()
                .body(OrderResponse.class);
    }

    /** 用排队编号查询订单库记录，供运维页面关联库存与订单结果。 */
    public List<Map<String, Object>> byRequest(String id) {
        return http.get()
                .uri("/internal/orders/by-request/{id}", id)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
    }
}
