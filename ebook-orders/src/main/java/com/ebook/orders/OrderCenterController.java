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

    /** 注入 Saga 下单入口和订单库查询服务。 */
    public OrderCenterController(SagaOrders saga, OrderStore orders) {
        this.saga = saga;
        this.orders = orders;
    }

    /** 向启动脚本返回服务标识、订单库名称与事务组件名称。 */
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "status", "ok", "database", "ebook_orders", "transaction", "Apache Camel Saga");
    }

    /** 执行 Saga 并返回订单，捕获执行异常后向调用方返回带 requestId 的失败响应。 */
    @PostMapping("/internal/orders")
    public ResponseEntity<?> place(@RequestBody SagaOrders.Command command) {
        try {
            return ResponseEntity.ok(saga.place(command));
        } catch (Exception error) {
            return ResponseEntity.internalServerError()
                    .body(Map.of("message", "下单失败，Saga 已触发库存补偿", "requestId", command.requestId()));
        }
    }

    /** 将可选 userId 传给订单库，支持个人和管理员订单列表。 */
    @GetMapping("/internal/orders")
    public List<Map<String, Object>> list(@RequestParam(required = false) Long userId) {
        return orders.list(userId);
    }

    /** 按请求编号返回数据库中的匹配记录，空列表表示没有该请求的已提交订单。 */
    @GetMapping("/internal/orders/by-request/{id}")
    public List<Map<String, Object>> byRequest(@PathVariable String id) {
        return orders.byRequest(id);
    }

    /** 将路径中的订单号和查询参数 userId、status 交给订单库更新。 */
    @PatchMapping("/internal/orders/{id}")
    public Map<String, Object> update(
            @PathVariable String id, @RequestParam Long userId, @RequestParam String status) {
        return orders.update(id, userId, status);
    }
}
