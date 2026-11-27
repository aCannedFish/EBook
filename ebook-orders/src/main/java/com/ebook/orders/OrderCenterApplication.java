package com.ebook.orders;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** EBook 的订单中心，使用独立订单库并通过 RPC 参与库存 Saga。 */
@SpringBootApplication
public class OrderCenterApplication {
    /** 启动订单中心的 Spring 容器，加载订单库连接、HTTP 接口和 Saga 路由。 */
    public static void main(String[] args) {
        SpringApplication.run(OrderCenterApplication.class, args);
    }
}
