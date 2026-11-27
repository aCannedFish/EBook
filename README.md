# EBook 书城

作业1至8均集成在同一个 EBook 书城中。React 页面访问 Spring Boot 的图书、购物车、订单和用户接口；一个 Python 客服助手通过当前用户的 JWT 读取同一份书目与库存，并在同一对话中处理库存、比价、荐书和门店政策。购物车结算后，Kafka 接收订单，订单中心请书城扣库存，再保存订单，书城处理完会主动把结果发给页面。查书时 Redis 暂存近期读过的资料，Sentinel 限制每秒进入详情接口的请求数。

## 启停

环境需要 JDK 21、Maven 3.8+、Node.js 18+、Python 3.10+、Docker Desktop 和 lsof。启动 Docker Desktop 后，在项目根目录执行：

```bash
./run-all.sh
./status-all.sh
./stop-all.sh
```

默认启动前端、书城后端、订单中心和 Agent，同时准备本项目的 MySQL、Kafka、Redis。启动前清理选定服务端口，等待 HTTP 与中间件健康检查通过后显示地址；启动失败会回收本次进程。各服务的运行日志保存在 `.logs/*-server.log`，在对应服务启动时清空，从本次启动重新记录。

| 服务 | 地址 | 端口 |
|---|---|---|
| React 前端 | http://127.0.0.1:5173 | 5173 |
| 书城后端 | http://127.0.0.1:8080 | 8080 |
| 订单中心 | http://127.0.0.1:8081 | 8081 |
| Agent | http://127.0.0.1:8000 | 8000 |
| Swagger UI | http://127.0.0.1:8080/swagger-ui/index.html | 8080 |
| 开发 MySQL | 127.0.0.1:3307 | 3307 |
| Kafka | 127.0.0.1:9092 | 9092 |
| Redis | 127.0.0.1:6379 | 6379 |

也可单独启动和停止某个服务：

```bash
./run-all.sh --frontend
./run-all.sh --backend
./run-all.sh --orders
./run-all.sh --agent
./stop-all.sh --frontend
./stop-all.sh --backend
./stop-all.sh --orders
./stop-all.sh --agent
```

各组件的 `run-local.sh`、`stop-local.sh` 进入同一套管理流程。启动书城后端或订单中心会同时准备这两个相互调用的服务。停止后端会停止订单中心及本项目中间件，保留数据库与 Redis 数据卷；单独停止订单中心保留其他服务。重复启动会先回收选定进程组并检查端口，重复停止可以安全执行。

后端脚本优先使用 `JAVA_HOME` 中的 JDK 21，其次查找 `.tools/jdk21/` 或 macOS 已安装的 JDK 21。首次构建会下载 Maven 依赖。前端缺少 `node_modules` 时执行 `npm ci`；Agent 首次建立 `.venv` 并安装 `requirements.txt`。首次加载政策向量模型时需要下载 `BAAI/bge-small-zh-v1.5`，缓存位于 `.tools/huggingface/`，后续复用本地文件。

本机中间件由 `scripts/infrastructure.py` 管理。MySQL 使用 `ebook-mysql-integrated` 与原数据卷，只在空库初始化书城数据。`infrastructure/sql/business.sql` 追加消息状态表、库存预留表和订单库，并按原订单号迁移已有订单；已有数据不覆盖。Kafka 与 Redis 使用 `infrastructure/compose.yaml` 中的固定容器名。首次运行需要下载镜像和 Maven 依赖。

## 登录

演示用户为 `DefaultUser / 123456`，管理员为 `admin / admin123`。登录后，前端保存 JWT，并随业务及 Agent 请求发送 Bearer 凭证；到期或收到 401 后返回登录页。管理员可以维护图书、库存与用户，普通用户只能访问自己的购物车、订单和资料。

## 功能

| 作业 | 实现位置 | 运行入口 |
|---|---|---|
| 1 | `ebook-agent/backend/api_design.py`、`ApiDesignPage.jsx`、原书城 `BookController` | 管理员登录后打开 `/contract` |
| 2 | `ebook-agent/backend/assistant/`、`backend/tools.py`、`backend/catalog.py` | `/assistant` |
| 3 | `ebook-agent/backend/assistant/`、`backend/guide/`、`data/policy.txt` | `/assistant` |
| 4 | `ebook-backend` 中 JWT 过滤器、安全配置和虚拟线程配置 | 书城业务接口及 Swagger UI |
| 5 | `architecture/OrderEvents`、Kafka、Spring SseEmitter | 购物车结算及 `/checkout/{id}` |
| 6 | `ebook-orders/` 先请书城扣库存，再写订单。写入失败时，请书城把这笔库存加回去（Camel Saga） | 购物车结算、管理员“运行检查” |
| 7 | `architecture/BookCache`、`BookLimiter` | `/api/v1/books/{id}` |
| 8 | 保存成交时的商品资料，在 10 万条测试书目上验证分类和价格索引 | 管理员 `/admin/operations` |

助手页面为 `/assistant`，左侧可以新建会话或打开历史会话。会话按登录用户保存在服务端，切页、刷新和重新登录后都可以继续；不同用户不能读取彼此的会话。页面通过 `/api/assistant/sessions` 管理会话，通过 `/{id}/messages` 提交问题，通过 `/{id}/events` 接收实时进度。`/api/assistant/chat` 保留为一次性同步问答接口。

每次模型请求都注册四个 Function Schema；Function Calling 解析动作、执行工具并回填结果，ReAct 循环记录 Thought、Action 和 Observation，直到模型给出最终答复。页面在工具开始和完成时立即更新步骤，生成任务在切页后继续，返回时会恢复已有结果。`check_inventory` 查询实际 MySQL 库存，竞品报价按作业要求模拟；`search_book_catalog` 查询同一份书目，`query_store_policy` 对政策文档进行分块、512 维 Embedding 和余弦 Top-K 检索。书目中没有的年份、评分和销量不会补造。

客服会话数据库默认为 `.local-data/assistant/sessions.sqlite3`，重启服务会保留。可通过 `ASSISTANT_SESSION_DB` 设置其他持久化路径。数据库不进入 Git 或课程源码包；服务重启前未完成的回复会标记中断，已保存的消息与步骤仍可查看。

书城“书籍列表”的排序框可选书名拼音、价格从低到高、价格从高到低，或先按分类、同类书按低价优先排列。后面三种顺序由 MySQL 在分页前计算，同价的图书以编号确定先后。关键词、分类和首字母筛选可与排序一起使用。

书目接口使用 `/api/v1/books`：GET 支持 `page=0`、`size=20`、`category`、`keyword`、`isbn` 和可选的 `sort`（默认 `id`，也支持 `price-asc`、`price-desc`、`category-price`）；GET `/{id}` 查询详情；管理员 POST 创建返回 201 和 Location，PATCH `/{id}/stock` 更新库存。购物车保留原有接口，订单与统计通过订单中心读取同一订单库。

购物车调用 `POST /api/orders` 提交订单后，书城收到 Kafka 的确认，返回 HTTP 202 和排队编号。后台从 Kafka 的 `order-events` 主题取出订单，浏览器通过 `GET /api/orders/{id}/stream` 等候处理结果（SSE）。订单中心用 Camel Saga 安排下单顺序，先让书城扣除购买数量，再把订单存入 `ebook_orders`。如果第二步失败，订单库撤销刚写的记录，书城把第一步扣掉的数量加回 `ebook_backend.books`。两个服务都按排队编号查重，避免一笔订单被处理两次。订单列表和统计都从订单中心读取数据，书名、ISBN 和单价取下单时保存的值。

查图书详情时先到 Redis 找，找不到才查 MySQL。已有图书的资料缓存 5 分钟，“查无此书”的结果保留 30 秒。图书或库存更新成功后，书城删除对应的旧缓存。Sentinel 将详情接口的上限设为每秒 5 个请求，超过时返回 HTTP 429 和 `Retry-After: 1`，提示一秒后再试。

管理员可在“运行检查”页对比下单成功和写订单失败后的库存、订单数，也可以直接查看缓存、40 个并发请求的结果和 MySQL 选用的索引。10万条模拟书目保存在 `ebook_benchmark.books`，图书结构与业务表一致；生成、建表与复合索引脚本位于 `ebook-backend/src/main/resources/benchmark-*.sql`。

## 模型配置

将 `ebook-agent/.env.example` 复制为 `.env`，填写 OpenAI 兼容模型接口的 `LLM_BASE_URL`、`LLM_API_KEY` 和 `LLM_MODEL`，重启 Agent 即可。密钥仅用于模型网关鉴权，不会出现在报告、截图或提交包中。未配置密钥时，统一客服助手可明确切换为离线演示；接口契约生成要求真实模型。

Agent 将书目字段、工具结果和检索到的课程模拟政策发送给模型。顾客 JWT 仅转发给本机书城以校验身份、读取书目，不进入模型提示词。订单、购物车、用户资料和密码不作为模型工具数据。

## 代码结构

```text
ebook-frontend/      原 React 书城及统一客服助手页面
ebook-backend/       原 Spring Boot 书城、JWT、Java 21 虚拟线程
ebook-orders/        订单数据库、下单步骤和下单时的商品资料
ebook-agent/         统一 Agent，包含 Function Calling 与 RAG/ReAct
scripts/services.py  端口清理、进程组管理、就绪检查
scripts/infrastructure.py 启停 MySQL、Kafka 和 Redis，创建本项目需要的表
infrastructure/      Kafka/Redis 配置及订单库迁移SQL
scripts/homework/    真实联调、截图、OpenAPI 校验与报告生成脚本
scripts/book_import/ 新增课程书目的来源记录、封面下载和种子数据导入
docs/assignments/    各次作业的正文、实际响应和浏览器截图
deliverables/        模板填写的报告和提交压缩包
```

实现参考课程提供的 `BookStore_s4` 分层及 Spring Security 组织方式、`course-retrieval-agent` 的检索工具设计，以及 `12 LLM Simple RAG.ipynb` 中 Embedding 列表、余弦相似度和 Top-K 检索流程。代码注释说明这些思路在现有书城中的衔接位置。

## 验证

```bash
# 先启动本项目开发数据库；测试使用单独的 ebook_integration_test 库。
cd ebook-backend
mvn test

cd ../ebook-agent
.venv/bin/python -m pytest

cd ../ebook-frontend
npm run build
```

Java 测试使用 JDK 21，覆盖 JWT 缺失、篡改、过期、越权、201/204 状态、分页与库存修改，并发送 200 个真实并发 HTTP 查询验证虚拟线程。Python 测试覆盖函数调用、异常回填、政策切分、向量检索、ReAct 解析和路由。报告中的截图直接采集自运行中的应用或独立工具。原图及 SHA-256 记录位于 `docs/assignments/`。

报告生成需安装 `requirements-docs.txt`，再执行 `python scripts/homework/build_reports.py`；模板保存在 `scripts/homework/templates/作业模版.docx`。真实模型重新联调脚本会调用配置的模型 API，执行前应确认仅使用课程模拟数据。

书城启动后，可用 `scripts/homework/verify_architecture.py` 检查订单推送、库存恢复、缓存、限流和 MySQL 执行计划。`scripts/homework/verify_checkout.cjs` 在浏览器中验证普通顾客的购物车结算、订单和购书统计。
