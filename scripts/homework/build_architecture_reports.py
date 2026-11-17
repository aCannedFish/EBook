"""按作业5至8的实际响应生成简洁报告，保留课程模板的样式、页脚及其余包部件。"""
from copy import deepcopy
from datetime import datetime
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
from zoneinfo import ZoneInfo
import json

from docx import Document
from lxml import etree

from report_document import build_report

ROOT = Path(__file__).resolve().parents[2]
DOCS = ROOT / "docs/assignments"
OUTPUT = ROOT / "deliverables"
TEMPLATE = ROOT / "scripts/homework/templates/作业模版.docx"
W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
P = "http://schemas.openxmlformats.org/package/2006/relationships"
CT = "http://schemas.openxmlformats.org/package/2006/content-types"


def read(number, name):
    return json.loads((DOCS / f"hw{number}" / name).read_text())


def report5():
    flow = read(5, "flow.json")
    accepted = flow["accepted"]
    return f"""## 一、排队下单
现有购物车通过 POST /api/orders 提交选中商品。后端将订单 JSON 通过 KafkaTemplate 发送到本机单节点 Kafka 的 order-events Topic，返回202、排队编号和订阅地址。前端随即进入订单进度页，消费处理在后台继续。本次提交响应耗时{accepted['elapsedMs']} ms。

![实际提交返回202及排队编号](screenshots/accepted.png)

## 二、异步消费
@KafkaListener 订阅 order-events，收到消息后将任务改为 PROCESSING，等待1500 ms模拟耗时处理，再调用订单中心完成库存扣减和订单创建。任务及结果保存在 order_jobs；重复消费已完成的任务会直接返回，订单中心也按 request_id 去重。

## 三、结果推送
GET /api/orders/{{id}}/stream 使用 Spring SseEmitter，先发送当前状态，消费完成后发送 result 事件并关闭连接。成功事件包含 SUCCEEDED、订单号、金额和商品快照；失败事件包含 FAILED 和错误说明。状态查询与订阅均校验当前用户的订单归属。真实 SSE 响应及 Kafka 日志随源码提交。

![消费者完成后推送的真实订单结果](screenshots/pushed-result.png)
"""


def report6():
    cases = read(6, "transactions.json")
    normal = cases["normal"]["proof"]["body"]
    failed = cases["exception"]["proof"]["body"]
    n = normal["inventory"]["items"][0]
    f = failed["inventory"]["items"][0]
    return f"""## 一、服务拆分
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
正常流程购买1本，库存从{n['stockBefore']}减为{n['stockAfter']}，该请求在订单库创建1张订单，预留状态为 CONFIRMED。异常流程在订单主表 INSERT 后主动抛出 RuntimeException：订单库本地事务回滚，Camel 补偿已完成的1本库存扣减，最终库存为{f['stockAfter']}本，与扣减前一致；该请求订单数为0，预留状态为 RELEASED。下图为原书城运维页面读取两个库后的真实结果，原始响应和异常日志同时提交。

![正常下单与异常补偿的数据库状态](screenshots/rollback.png)
"""


def report7():
    pressure = read(7, "pressure.json")
    return f"""## 一、缓存
GET /api/v1/books/{{id}} 使用 Redis Cache-Aside：先查缓存，未命中再查 MySQL 并缓存5分钟。更新图书或扣减库存后删除对应缓存，事务内的删除在 afterCommit 执行。不存在的图书缓存空值30秒，重复查询直接返回404，防止缓存穿透。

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
使用运维页面的并发请求工具，同时发起40个真实详情请求，HTTP 200为{pressure['counts'].get('200', 0)}次，HTTP 429为{pressure['counts'].get('429', 0)}次。自编 Python 并发验证脚本、逐请求CSV与原始JSON响应随包提交。

![缓存命中、空值命中与40并发429响应](screenshots/rate-limit.png)
"""


def report8():
    result = read(8, "explain.json")["body"]
    plan = result["explain"][0]
    return f"""## 一、表结构
建表DDL见 schema.sql，包含 users、books、orders、order_items。主键均为 BIGINT AUTO_INCREMENT；用户名、邮箱、ISBN及订单号设置唯一约束。价格按整元保存为 INT，数量为正整数，金额和库存设置非负检查；order_items.order_id 关联订单主键。

## 二、冗余字段
orders.username_snapshot 保存下单时用户名，items_snapshot 用JSON保存图书名称、ISBN、数量和成交单价；order_items 另存 title_snapshot、isbn_snapshot、unit_price。订单列表可直接读取快照，减少跨库查询，图书改名或下架后仍能显示原成交内容，以存储空间换取查询效率和历史记录稳定性。

## 三、复合索引
业务图书表与性能测试库使用相同字段类型及索引。生成脚本向 ebook_benchmark.books 插入{result['bookCount']}条模拟数据并执行 ANALYZE TABLE，使用(category, price)复合索引。下列查询按分类等值过滤、按价格范围扫描，并返回索引覆盖的字段。

```sql
CREATE INDEX idx_books_category_price ON books(category, price);
EXPLAIN SELECT id, category, price
FROM ebook_benchmark.books
WHERE category='计算机' AND price BETWEEN 50 AND 100
ORDER BY price, id LIMIT 20;
```

## 四、执行计划
type={plan['type']}，表示索引范围扫描；key={plan['key']}，确认使用所建复合索引；key_len={plan['key_len']}，使用分类与价格两部分。rows={plan['rows']}为优化器估算的扫描行数，filtered={plan['filtered']}%为估算过滤比例。Extra 为 {plan['Extra']}：Using where 表示执行条件过滤，Using index 表示所需列可从索引读取。InnoDB二级索引包含主键id，因此该查询可由索引覆盖。

![10万条图书上的真实MySQL执行计划](screenshots/explain.png)
"""


def preserve_template(staging: Path, output: Path, number: int):
    """复制参考包，只替换正文并追加真实图片关系，保留原样式、页脚和不透明部件。"""
    with ZipFile(TEMPLATE) as reference, ZipFile(staging) as generated:
        original = {name: reference.read(name) for name in reference.namelist()}
        root = etree.fromstring(original["word/document.xml"])
        body = root.find(f"{{{W}}}body")
        paragraphs = body.findall(f"{{{W}}}p")
        for index, text in [(0, datetime.now(ZoneInfo("Asia/Shanghai")).strftime("%Y-%m-%d")),
                            (1, f"应用系统体系架构 — 作业{number}"),
                            (2, "学号：524031910113    姓名：俞冠廷    得分：________")]:
            nodes = paragraphs[index].findall(f".//{{{W}}}t")
            nodes[0].text = text
            for node in nodes[1:]:
                node.text = ""
        section = deepcopy(body.find(f"{{{W}}}sectPr"))
        for child in list(body)[4:]:
            body.remove(child)
        made = etree.fromstring(generated.read("word/document.xml")).find(f"{{{W}}}body")
        styles = Document(TEMPLATE).styles
        normal_style = styles["Normal"].style_id
        heading_style = styles["Heading 2"].style_id
        rels = etree.fromstring(original["word/_rels/document.xml.rels"])
        made_rels = etree.fromstring(generated.read("word/_rels/document.xml.rels"))
        added, mapping = {}, {}
        for index, relation in enumerate(made_rels):
            if not relation.get("Type", "").endswith("/image"):
                continue
            target = relation.get("Target")
            new_target = "media/hw" + str(number) + "-" + Path(target).name
            new_id = f"rIdHW{number}_{index}"
            mapping[relation.get("Id")] = new_id
            added["word/" + new_target] = generated.read("word/" + target)
            etree.SubElement(rels, f"{{{P}}}Relationship", Id=new_id,
                             Type=relation.get("Type"), Target=new_target)
        for child in list(made)[4:]:
            if child.tag == f"{{{W}}}sectPr":
                continue
            child = deepcopy(child)
            for style in child.findall(f".//{{{W}}}pStyle"):
                if style.get(f"{{{W}}}val") == heading_style:
                    style.set(f"{{{W}}}val", normal_style)
                    properties = style.getparent()
                    for numbering in list(properties.findall(f"{{{W}}}numPr")):
                        properties.remove(numbering)
                    etree.SubElement(properties, f"{{{W}}}outlineLvl", {f"{{{W}}}val": "1"})
            for blip in child.findall(".//{http://schemas.openxmlformats.org/drawingml/2006/main}blip"):
                old_id = blip.get(f"{{{R}}}embed")
                if old_id in mapping:
                    blip.set(f"{{{R}}}embed", mapping[old_id])
            body.append(child)
        body.append(section)
        types = etree.fromstring(original["[Content_Types].xml"])
        if not any(item.get("Extension") == "png" for item in types):
            etree.SubElement(types, f"{{{CT}}}Default", Extension="png", ContentType="image/png")
        changed = {
            "word/document.xml": etree.tostring(root, xml_declaration=True, encoding="UTF-8", standalone=True),
            "word/_rels/document.xml.rels": etree.tostring(rels, xml_declaration=True, encoding="UTF-8", standalone=True),
            "[Content_Types].xml": etree.tostring(types, xml_declaration=True, encoding="UTF-8", standalone=True),
        }
        with ZipFile(output, "w", ZIP_DEFLATED) as final:
            for part, value in original.items():
                final.writestr(part, changed.get(part, value))
            for part, value in added.items():
                final.writestr(part, value)
    with ZipFile(output) as final:
        assert final.testzip() is None
        for part, value in original.items():
            if part not in changed:
                assert final.read(part) == value, part


def main():
    OUTPUT.mkdir(exist_ok=True)
    staging = ROOT / ".tools/assignments5-8/staging"
    staging.mkdir(parents=True, exist_ok=True)
    for number, factory in [(5, report5), (6, report6), (7, report7), (8, report8)]:
        source = DOCS / f"hw{number}/report.md"
        source.write_text(factory(), encoding="utf-8")
        temporary = staging / f"hw{number}.docx"
        build_report(source, temporary, number)
        output = OUTPUT / f"524031910113-作业{number}.docx"
        preserve_template(temporary, output, number)
        print(f"模板部件保留检查通过：{output.name}")


if __name__ == "__main__":
    main()
