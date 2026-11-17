## 一、排队下单
现有购物车通过 POST /api/orders 提交选中商品。后端将订单 JSON 通过 KafkaTemplate 发送到本机单节点 Kafka 的 order-events Topic，返回202、排队编号和订阅地址。前端随即进入订单进度页，消费处理在后台继续。本次提交响应耗时381 ms。

![实际提交返回202及排队编号](screenshots/accepted.png)

## 二、异步消费
@KafkaListener 订阅 order-events，收到消息后将任务改为 PROCESSING，等待1500 ms模拟耗时处理，再调用订单中心完成库存扣减和订单创建。任务及结果保存在 order_jobs；重复消费已完成的任务会直接返回，订单中心也按 request_id 去重。

## 三、结果推送
GET /api/orders/{id}/stream 使用 Spring SseEmitter，先发送当前状态，消费完成后发送 result 事件并关闭连接。成功事件包含 SUCCEEDED、订单号、金额和商品快照；失败事件包含 FAILED 和错误说明。状态查询与订阅均校验当前用户的订单归属。真实 SSE 响应及 Kafka 日志随源码提交。

![消费者完成后推送的真实订单结果](screenshots/pushed-result.png)
