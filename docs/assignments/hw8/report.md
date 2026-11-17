## 一、表结构
建表DDL见 schema.sql，包含 users、books、orders、order_items。主键均为 BIGINT AUTO_INCREMENT；用户名、邮箱、ISBN及订单号设置唯一约束。价格按整元保存为 INT，数量为正整数，金额和库存设置非负检查；order_items.order_id 关联订单主键。

## 二、冗余字段
orders.username_snapshot 保存下单时用户名，items_snapshot 用JSON保存图书名称、ISBN、数量和成交单价；order_items 另存 title_snapshot、isbn_snapshot、unit_price。订单列表可直接读取快照，减少跨库查询，图书改名或下架后仍能显示原成交内容，以存储空间换取查询效率和历史记录稳定性。

## 三、复合索引
业务图书表与性能测试库使用相同字段类型及索引。生成脚本向 ebook_benchmark.books 插入100000条模拟数据并执行 ANALYZE TABLE，使用(category, price)复合索引。下列查询按分类等值过滤、按价格范围扫描，并返回索引覆盖的字段。

```sql
CREATE INDEX idx_books_category_price ON books(category, price);
EXPLAIN SELECT id, category, price
FROM ebook_benchmark.books
WHERE category='计算机' AND price BETWEEN 50 AND 100
ORDER BY price, id LIMIT 20;
```

## 四、执行计划
type=range，表示索引范围扫描；key=idx_books_category_price，确认使用所建复合索引；key_len=486，使用分类与价格两部分。rows=6002为优化器估算的扫描行数，filtered=100%为估算过滤比例。Extra 为 Using where; Using index：Using where 表示执行条件过滤，Using index 表示所需列可从索引读取。InnoDB二级索引包含主键id，因此该查询可由索引覆盖。

![10万条图书上的真实MySQL执行计划](screenshots/explain.png)
