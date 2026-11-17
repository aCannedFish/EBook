## 一、服务拆分
书城后端8080维护 ebook_backend.books 库存；订单中心8081维护独立的 ebook_orders.orders 和 order_items。购物车、订单列表及统计接口已接入订单中心。订单中心通过带服务凭证的 HTTP RPC 调用库存预留、确认和补偿接口。

## 二、事务编排
使用 Apache Camel 4.8.5 Saga。ebook-order-saga 先执行库存预留，再开启订单库本地事务写入订单。库存参与方注册 direct:restore-inventory 补偿路由和 direct:confirm-inventory 完成路由，框架在后续步骤抛出异常时调用补偿。库存预留按 request_id 记录，条件更新防止超卖；补偿只恢复 RESERVED 状态，重复回调不会重复增加库存。

```java
.saga().propagation(SagaPropagation.SUPPORTS)
.option("requestId", header("requestId"))
.compensation("direct:restore-inventory")
.completion("direct:confirm-inventory")
```

## 三、测试结果
正常流程购买1本，库存从16减为15，该请求在订单库创建1张订单，预留状态为 CONFIRMED。异常流程在订单主表 INSERT 后主动抛出 RuntimeException：订单库本地事务回滚，Camel 补偿已完成的1本库存扣减，最终库存为15本，与扣减前一致；该请求订单数为0，预留状态为 RELEASED。下图为原书城运维页面读取两个库后的真实结果，原始响应和异常日志同时提交。

![正常下单与异常补偿的数据库状态](screenshots/rollback.png)
