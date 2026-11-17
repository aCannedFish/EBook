# EBook 订单中心

本服务与书城后端共同完成下单，默认监听 `127.0.0.1:8081`，使用独立的 `ebook_orders` 数据库。用户通过原书城的购物车和订单页面使用它。原书城继续维护用户、图书和库存。

在项目根目录执行 `./run-all.sh` 启动全部服务。`./run-all.sh --orders` 会准备中间件，并同时启动订单中心和书城后端。`./stop-all.sh --orders` 停止本服务，`./stop-all.sh` 停止全部服务并保留数据。

`SagaOrders` 使用 Apache Camel 4.8.5 的 Saga EIP。`direct:reserve-inventory` 通过 HTTP 调用书城的库存预留接口，随后 `OrderStore` 在本地事务中创建订单。库存步骤注册补偿和完成路由，订单写入失败时，Camel 调用库存恢复接口。库存和订单以请求编号保证重复调用不产生额外扣减或重复订单。

订单主表保存用户名和商品JSON快照，明细保存图书名称、ISBN及成交单价。`business.sql` 会迁移原书城已有订单，重复启动不会覆盖订单状态。

内部 RPC 使用 `X-EBook-Service-Key`，两侧通过同一个 `EBOOK_INTERNAL_KEY` 配置。订单中心在 `/health` 提供就绪检查。`POST /internal/orders` 执行下单，`GET /internal/orders` 读取订单，`PATCH /internal/orders/{id}` 修改状态。用户身份和管理员故障模拟权限由书城验证后传入。

核心流程参考 [Apache Camel Saga 文档](https://camel.apache.org/components/4.8.x/eips/saga-eip.html)。本项目使用 `InMemorySagaService` 编排本机进程内的 Saga，课程要求的订单写入异常由真实RPC补偿并验证。
