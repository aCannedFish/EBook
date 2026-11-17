## 一、缓存
GET /api/v1/books/{id} 使用 Redis Cache-Aside：先查缓存，未命中再查 MySQL 并缓存5分钟。更新图书或扣减库存后删除对应缓存，事务内的删除在 afterCommit 执行。不存在的图书缓存空值30秒，重复查询直接返回404，防止缓存穿透。

真实验证中，同一有效书号两次返回200，响应头 X-Book-Cache 依次为 MISS、HIT；同一不存在书号两次返回404，空值命中计数增加1。四次查询的详情查库计数仅增加2。

## 二、限流
接入 Sentinel 1.8.8，为 book-detail 资源设置 QPS=5。详情接口通过 SphU.entry 进入资源，FlowRuleManager 加载规则；触发 BlockException 后返回HTTP 429和 Retry-After: 1。

```java
FlowRule rule = new FlowRule("book-detail");
rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
rule.setCount(5);
FlowRuleManager.loadRules(List.of(rule));
```

## 三、压测
使用运维页面的并发请求工具，同时发起40个真实详情请求，HTTP 200为5次，HTTP 429为35次。自编 Python 并发验证脚本、逐请求CSV与原始JSON响应随包提交。

![缓存命中、空值命中与40并发429响应](screenshots/rate-limit.png)
