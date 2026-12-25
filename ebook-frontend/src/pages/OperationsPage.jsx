import { useState } from "react";
import {
  Alert,
  Button,
  Card,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
  Typography,
} from "antd";
import { useLoaderData, useLocation, useNavigate } from "react-router-dom";
import {
  fetchArchitecture,
  probeDetail,
  submitOrder,
  watchOrder,
} from "../api/orderApi";
import { ensureBooksLoaded } from "../data/appStore";
import { requireAdminSnapshot } from "../routes/authRouteHandlers";
import { ApiDesignPanel } from "./ApiDesignPage";
import "./OperationsPage.css";

/** 先核验管理员身份，再读取书目、缓存计数和限流配置作为演示初始值。 */
export async function operationsLoader() {
  requireAdminSnapshot();
  const books = await ensureBooksLoaded();
  let state = null;
  let stateError = "";
  try {
    state = await fetchArchitecture();
  } catch (failure) {
    stateError = failure?.message || "无法读取运行状态";
  }
  return { books, state, stateError };
}

/** 等待指定毫秒数，让上一轮详情测试的流量退出统计窗口。 */
const sleep = (milliseconds) =>
  new Promise((resolve) => setTimeout(resolve, milliseconds));

/** JSON 列保存的订单结果在界面中展开为对象，字段和值保持服务器返回内容。 */
function eventDisplay(event) {
  return {
    ...event,
    result:
      typeof event.result === "string"
        ? JSON.parse(event.result)
        : event.result,
  };
}

/** 管理员在原书城中检查真实订单回调、跨库状态、缓存、MySQL 执行计划与接口设计。 */
export default function OperationsPage() {
  const { books, state, stateError } = useLoaderData();
  const location = useLocation();
  const navigate = useNavigate();
  const activeTab = location.pathname.startsWith("/contract")
    ? "contract"
    : "operations";

  const [bookId, setBookId] = useState(Number(books[0]?.id));
  const [accepted, setAccepted] = useState(null);
  const [events, setEvents] = useState([]);
  const [proofs, setProofs] = useState([]);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState(null);
  const [cacheResult, setCacheResult] = useState(null);
  const [pressure, setPressure] = useState(null);
  const [benchmark, setBenchmark] = useState(null);

  /** 按选中的书号提交一本书，保存 202 响应，订阅结果后再读取该请求的跨库记录。 */
  async function place(simulateFailure) {
    setBusy("order");
    setError(null);
    setAccepted(null);
    setEvents([]);
    try {
      const response = await submitOrder([{ bookId, qty: 1 }], simulateFailure);
      setAccepted(response);
      await watchOrder(response.body.id, (body, transport) =>
        setEvents((previous) => [...previous, { body, transport }]),
      );
      const proof = await fetchArchitecture(`/orders/${response.body.id}`);
      setProofs((previous) => [...previous, proof]);
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy("");
    }
  }

  /** 清除两个指定缓存键，分别查询两次有效和缺失图书，保留计数器前后快照。 */
  async function checkCache() {
    setBusy("cache");
    setError(null);
    try {
      await sleep(1100);
      await fetchArchitecture(`/cache/${bookId}`, { method: "DELETE" });
      await fetchArchitecture("/cache/999999999", { method: "DELETE" });
      // 两个键已清除。用读取前后的累计计数之差验证本轮四次请求实际查库几次。
      const before = await fetchArchitecture();
      const responses = [];
      for (const id of [bookId, bookId, 999999999, 999999999]) {
        responses.push({ id, ...(await probeDetail(id)) });
      }
      const after = await fetchArchitecture();
      setCacheResult({ responses, before: before.cache, after: after.cache });
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy("");
    }
  }

  /** 在同一批次发出 40 个详情请求，以实际 HTTP 状态码汇总放行和拒绝次数。 */
  async function runPressure() {
    setBusy("pressure");
    setError(null);
    try {
      await sleep(1100);
      const responses = await Promise.all(
        Array.from({ length: 40 }, () => probeDetail(bookId)),
      );
      // 按实际状态计数，跨统计窗口时允许的请求数可能变化。
      const counts = responses.reduce(
        (result, response) => ({
          ...result,
          [response.status]: (result[response.status] || 0) + 1,
        }),
        {},
      );
      setPressure({ concurrentRequests: 40, counts, responses });
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy("");
    }
  }

  /** 请求后端生成测试数据并执行 EXPLAIN，把返回的行数、SQL 和计划放入页面。 */
  async function analyze() {
    setBusy("benchmark");
    setError(null);
    try {
      setBenchmark(await fetchArchitecture("/benchmark", { method: "POST" }));
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy("");
    }
  }

  const operationsContent = (
    <Space orientation="vertical" size={14} style={{ width: "100%" }}>
      {stateError ? <Alert type="warning" showIcon message={stateError} /> : null}
      {error ? <Alert type="error" showIcon message={error} /> : null}
      <Card size="small" title="订单处理" className="order-operations">
        <Space wrap>
          <Select
            style={{ width: 380, maxWidth: "100%" }}
            value={bookId}
            onChange={setBookId}
            showSearch
            optionFilterProp="label"
            options={books.map((book) => ({
              value: Number(book.id),
              label: `${book.id} · ${book.title}`,
            }))}
          />
          <Button
            type="primary"
            disabled={Boolean(busy)}
            onClick={() => place(false)}
          >
            正常下单
          </Button>
          <Button danger disabled={Boolean(busy)} onClick={() => place(true)}>
            模拟入库失败
          </Button>
        </Space>
        <div className="ops-meta-bar ops-meta-bar--spaced">
          <span>Topic：{state?.topic ?? "-"}</span>
          <span>库存库：{state?.inventoryDatabase ?? "-"}</span>
          <span>订单库：{state?.orderDatabase ?? "-"}</span>
        </div>
        {accepted ? (
          <div className="order-accepted">
            <Typography.Text code>
              {accepted.request.method} {accepted.request.path}
            </Typography.Text>
            <pre>{JSON.stringify(accepted.request.body, null, 2)}</pre>
            <Tag color="blue">HTTP {accepted.httpStatus}</Tag>
            <pre>{JSON.stringify(accepted.body, null, 2)}</pre>
          </div>
        ) : null}
        {events.length ? (
          <div className="order-push-events">
            <Typography.Title level={5}>SSE 推送</Typography.Title>
            {events.map((event, index) => (
              <div className="order-pushed-event" key={index}>
                <Typography.Text code>
                  GET {event.transport.path}
                </Typography.Text>
                <div>
                  <Tag color="green">HTTP {event.transport.httpStatus}</Tag>
                  <Tag>event: {event.transport.event}</Tag>
                  {event.transport.contentType}
                </div>
                <pre>{JSON.stringify(eventDisplay(event.body), null, 2)}</pre>
              </div>
            ))}
          </div>
        ) : null}
      </Card>
      {proofs.length ? (
        <Card size="small" title="跨库状态" className="saga-proof">
          {proofs.map((proof) => (
            <div key={proof.job.id} style={{ marginBottom: 16 }}>
              <Typography.Paragraph style={{ marginBottom: 8 }}>
                排队编号：{proof.job.id}　状态：{proof.job.status}　预留状态：
                {proof.inventory.status}
              </Typography.Paragraph>
              <Table
                size="small"
                pagination={false}
                rowKey="bookId"
                dataSource={proof.inventory.items}
                columns={[
                  { title: "图书", dataIndex: "title" },
                  { title: "扣减前库存", dataIndex: "stockBefore" },
                  { title: "处理后库存", dataIndex: "stockAfter" },
                  { title: "购买数量", dataIndex: "qty" },
                ]}
              />
              <Typography.Paragraph style={{ marginTop: 8, marginBottom: 0 }}>
                ebook_orders 中该请求订单数：0 → {proof.orders.length}
              </Typography.Paragraph>
            </div>
          ))}
        </Card>
      ) : null}
      <Card size="small" title="缓存与限流" className="cache-operations">
        <Space wrap align="center">
          <span className="ops-inline-meta">
            限流阈值：{state?.limiter?.qps ?? "-"} QPS
          </span>
          <Button disabled={Boolean(busy)} onClick={checkCache}>
            检查缓存
          </Button>
          <Button disabled={Boolean(busy)} onClick={runPressure}>
            并发请求40次
          </Button>
        </Space>
        {cacheResult ? (
          <div className="cache-result">
            <Table
              style={{ marginTop: 12 }}
              size="small"
              pagination={false}
              rowKey={(_, index) => index}
              dataSource={cacheResult.responses}
              columns={[
                { title: "图书ID", dataIndex: "id" },
                { title: "HTTP", dataIndex: "status" },
                { title: "X-Book-Cache", dataIndex: "cache" },
                { title: "耗时ms", dataIndex: "elapsedMs" },
              ]}
            />
            <Typography.Paragraph style={{ marginTop: 8, marginBottom: 0 }}>
              数据库加载：{cacheResult.before.databaseLoads} →{" "}
              {cacheResult.after.databaseLoads}；缓存命中：
              {cacheResult.before.hits} → {cacheResult.after.hits}；空值命中：
              {cacheResult.before.nullHits} → {cacheResult.after.nullHits}
            </Typography.Paragraph>
          </div>
        ) : null}
        {pressure ? (
          <div className="pressure-result">
            <Typography.Paragraph style={{ marginTop: 10, marginBottom: 6 }}>
              并发请求：{pressure.concurrentRequests}　HTTP 200：
              {pressure.counts[200] || 0}　HTTP 429：{pressure.counts[429] || 0}
            </Typography.Paragraph>
            <pre>
              {JSON.stringify(
                pressure.responses.find((response) => response.status === 429),
                null,
                2,
              )}
            </pre>
          </div>
        ) : null}
      </Card>
      <Card size="small" title="索引分析" className="database-operations">
        <Button
          loading={busy === "benchmark"}
          disabled={Boolean(busy)}
          onClick={analyze}
        >
          生成10万书目并分析
        </Button>
        {benchmark ? (
          <div className="benchmark-result" style={{ marginTop: 12 }}>
            <Typography.Paragraph style={{ marginBottom: 8 }}>
              数据库：{benchmark.database}　books 行数：{benchmark.bookCount}
              　索引：{benchmark.index}
            </Typography.Paragraph>
            <pre>{benchmark.query}</pre>
            <Table
              size="small"
              pagination={false}
              rowKey="id"
              dataSource={benchmark.explain}
              columns={["type", "key", "rows", "filtered", "Extra"].map(
                (key) => ({ title: key, dataIndex: key }),
              )}
            />
          </div>
        ) : null}
      </Card>
    </Space>
  );

  return (
    <section className="page card" aria-label="系统运维">
      <header className="page__header">
        <Typography.Title level={3} className="page__title">
          系统运维
        </Typography.Title>
      </header>
      <div className="page__section">
        <Tabs
          activeKey={activeTab}
          onChange={(key) =>
            navigate(key === "contract" ? "/contract" : "/admin/operations")
          }
          items={[
            {
              key: "operations",
              label: "运行检查",
              children: operationsContent,
            },
            {
              key: "contract",
              label: "接口设计",
              children: <ApiDesignPanel />,
            },
          ]}
        />
      </div>
    </section>
  );
}
