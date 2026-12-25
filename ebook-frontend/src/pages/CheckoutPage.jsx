import { useEffect, useState } from "react";
import { Alert, Button, Space, Steps, Typography } from "antd";
import { Link, useLoaderData } from "react-router-dom";
import { fetchOrderJob, watchOrder } from "../api/orderApi";
import { ensureBooksLoaded, ensureCartLoaded } from "../data/appStore";
import { requireAuthSnapshot } from "../routes/authRouteHandlers";

/** 用路由参数 queueId 读取当前用户的订单任务，刷新时可直接恢复已保存的结果。 */
export async function checkoutLoader({ params }) {
  requireAuthSnapshot();
  return fetchOrderJob(params.queueId);
}

/** 结算提交后立即进入进度页，SSE 返回最终状态；刷新时从服务端恢复排队结果。 */
export default function CheckoutPage() {
  const initial = useLoaderData();
  const [job, setJob] = useState(initial);
  const [error, setError] = useState(null);
  const terminal = ["SUCCEEDED", "FAILED"].includes(job.status);

  useEffect(() => {
    setJob(initial);
    if (["SUCCEEDED", "FAILED"].includes(initial.status)) {
      if (initial.status === "SUCCEEDED") {
        Promise.all([ensureBooksLoaded(true), ensureCartLoaded(true)]).catch(
          (failure) => setError(failure.message),
        );
      }
      return;
    }
    // 未结束的任务从快照转入 SSE 订阅，离开页面时用 signal 关闭浏览器连接。
    const controller = new AbortController();
    watchOrder(
      initial.id,
      (event) => {
        setJob(event);
        if (event.status === "SUCCEEDED") {
          Promise.all([ensureBooksLoaded(true), ensureCartLoaded(true)]).catch(
            (failure) => setError(failure.message),
          );
        }
      },
      controller.signal,
    ).catch((failure) => {
      if (!controller.signal.aborted) {
        setError(failure.message);
      }
    });
    return () => controller.abort();
  }, [initial]);

  const result =
    typeof job.result === "string" ? JSON.parse(job.result) : job.result;
  return (
    <section className="page card checkout-page" aria-label="订单进度">
      <header className="page__header">
        <Typography.Title level={3} className="page__title">订单进度</Typography.Title>
      </header>
      <div className="page__section">
        <Steps
          current={terminal ? 2 : job.status === "PROCESSING" ? 1 : 0}
          status={job.status === "FAILED" ? "error" : "process"}
          items={[
            { title: "已排队" },
            { title: "正在处理" },
            { title: "处理完成" },
          ]}
        />
        <Typography.Paragraph style={{ marginTop: 20, marginBottom: 12 }}>
          排队编号：<span className="mono-num">{job.id}</span>
        </Typography.Paragraph>
        <Alert
          type={
            job.status === "FAILED"
              ? "error"
              : job.status === "SUCCEEDED"
                ? "success"
                : "info"
          }
          showIcon
          message={job.message}
        />
        {result ? (
          <Typography.Paragraph style={{ marginTop: 14, marginBottom: 0 }}>
            订单号：<span className="mono-num">{result.id}</span>，金额：
            <span className="price-display price-display--sm" style={{ marginLeft: 4 }}>
              <span className="price-display__symbol">￥</span>
              {Number(result.totalPrice).toFixed(2)}
            </span>
          </Typography.Paragraph>
        ) : null}
        {error ? (
          <Alert type="warning" showIcon message={error} style={{ marginTop: 14 }} />
        ) : null}
        <Space style={{ marginTop: 20 }}>
          <Link to="/orders">
            <Button type="primary" disabled={!terminal}>
              查看订单
            </Button>
          </Link>
          <Link to="/cart">
            <Button>返回购物车</Button>
          </Link>
        </Space>
      </div>
    </section>
  );
}
