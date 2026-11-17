package com.ebook.orders;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 订单中心的内部 RPC；用户侧鉴权与故障演示权限由书城网关处理。 */
@RestController
public class OrderCenterController {
    private final SagaOrders saga;
    private final OrderStore orders;

    public OrderCenterController(SagaOrders saga, OrderStore orders) {
        this.saga = saga;
        this.orders = orders;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "status", "ok", "database", "ebook_orders", "transaction", "Apache Camel Saga");
    }

    @PostMapping("/internal/orders")
    public ResponseEntity<?> place(@RequestBody SagaOrders.Command command) {
        try {
            return ResponseEntity.ok(saga.place(command));
        } catch (Exception error) {
            return ResponseEntity.internalServerError()
                    .body(Map.of("message", "下单失败，Saga 已触发库存补偿", "requestId", command.requestId()));
        }
    }

    @GetMapping("/internal/orders")
    public List<Map<String, Object>> list(@RequestParam(required = false) Long userId) {
        return orders.list(userId);
    }

    @GetMapping("/internal/orders/by-request/{id}")
    public List<Map<String, Object>> byRequest(@PathVariable String id) {
        return orders.byRequest(id);
    }

    @PatchMapping("/internal/orders/{id}")
    public Map<String, Object> update(
            @PathVariable String id, @RequestParam Long userId, @RequestParam String status) {
        return orders.update(id, userId, status);
    }
}
