# EBook 订单中心

本服务与书城后端共同完成下单，默认监听 `127.0.0.1:8081`，使用独立的 `ebook_orders` 数据库。用户通过原书城的购物车和订单页面使用它。原书城继续维护用户、图书和库存。

在项目根目录执行 `./run-all.sh` 启动全部服务。`./run-all.sh --orders` 会准备中间件，并同时启动订单中心和书城后端。`./stop-all.sh --orders` 停止本服务，`./stop-all.sh` 停止全部服务并保留数据。

书城和订单中心各用自己的数据库。`SagaOrders` 使用 Apache Camel 4.8.5 的 Saga 规定下单顺序。第一步（`direct:reserve-inventory`），订单中心通过 HTTP 请书城扣除购买数量，并记录这笔订单扣了几本。第二步，`OrderStore` 创建订单。写入成功时，书城确认扣库。若写入失败，订单数据库撤销这次写入，Camel 请书城把刚才扣掉的数量加回去。两个服务都检查请求编号，遇到同一笔请求时避免重复扣库或重复生成订单。

创建订单时，主表记录当时的用户名和商品资料（JSON），明细表另存书名、ISBN 和成交单价，以便日后查看原始成交记录。`business.sql` 会迁移原书城已有订单，重复启动不会覆盖订单状态。

两个服务通过 HTTP 调用彼此的接口（RPC）。调用时用 `X-EBook-Service-Key` 验证服务身份，两边从 `EBOOK_INTERNAL_KEY` 取相同的值。`/health` 用于检查订单中心是否就绪。`POST /internal/orders` 执行下单，`GET /internal/orders` 读取订单，`PATCH /internal/orders/{id}` 修改状态。用户身份和管理员故障模拟权限由书城验证后传入。

Camel 用 `InMemorySagaService` 在内存中记录这笔订单进行到哪一步。实际库存和订单分别保存在各自的 MySQL 库中。[Apache Camel Saga 文档](https://camel.apache.org/components/4.8.x/eips/saga-eip.html)
