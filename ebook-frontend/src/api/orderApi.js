import { API_BASE_URL, request } from "./backendApi";
import { authHeaders, notifyUnauthorized } from "./auth";

/** 订单提交返回真实 HTTP 状态；状态与事件从书城后端读取，供结算页和管理员运维页共用。 */
export function submitOrder(items, simulateFailure = false) {
  const body = { items, simulateFailure };
  return request("/api/orders", {
    method: "POST",
    body: JSON.stringify(body),
    withResponse: true,
  }).then((response) => ({
    ...response,
    request: { method: "POST", path: "/api/orders", body },
  }));
}

/** 用排队编号读取服务端任务快照，进入或刷新进度页时据此判断是否订阅。 */
export function fetchOrderJob(id) {
  return request(`/api/orders/${encodeURIComponent(id)}`);
}

/** 以管理员的登录凭证访问运行检查接口，options 可指定清缓存或执行分析的请求方法。 */
export function fetchArchitecture(path = "", options = {}) {
  return request(`/api/admin/architecture${path}`, options);
}

/** 按 SSE 空行分帧，保留跨网络分片的 UTF-8 字符。JWT 使用请求头发送。 */
export async function watchOrder(id, onEvent, signal) {
  const response = await fetch(
    `${API_BASE_URL}/api/orders/${encodeURIComponent(id)}/stream`,
    {
      headers: { ...authHeaders(), Accept: "text/event-stream" },
      signal,
    },
  );
  if (response.status === 401) {
    notifyUnauthorized();
  }
  if (!response.ok) {
    throw new Error(`订单进度接口返回 HTTP ${response.status}`);
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  try {
    while (true) {
      const { value, done } = await reader.read();
      // 网络分片可能拆开中文字符或事件帧，解码器保留字节状态，buffer 保留尚未结束的帧。
      buffer += decoder.decode(value, { stream: !done });
      buffer = buffer.replace(/\r\n/g, "\n");
      let boundary;
      while ((boundary = buffer.indexOf("\n\n")) >= 0) {
        const frame = buffer.slice(0, boundary);
        buffer = buffer.slice(boundary + 2);
        // 同一 SSE 事件可包含多行 data，按协议拼接后再解析 JSON。
        const data = frame
          .split("\n")
          .filter((line) => line.startsWith("data:"))
          .map((line) => line.slice(5).trimStart())
          .join("\n");
        if (data) {
          const event = JSON.parse(data);
          const name =
            frame
              .split("\n")
              .find((line) => line.startsWith("event:"))
              ?.slice(6)
              .trim() || "message";
          onEvent(event, {
            event: name,
            httpStatus: response.status,
            contentType: response.headers.get("content-type"),
            path: new URL(response.url).pathname,
          });
          if (["SUCCEEDED", "FAILED"].includes(event.status)) {
            return;
          }
        }
      }
      if (done) {
        throw new Error("订单进度连接中断，请刷新读取最新状态");
      }
    }
  } finally {
    await reader.cancel().catch(() => {});
    reader.releaseLock();
  }
}

/** 压测保留每个请求的真实状态与缓存响应头，429 作为验证结果返回。 */
export async function probeDetail(id) {
  const started = performance.now();
  const response = await fetch(
    `${API_BASE_URL}/api/v1/books/${encodeURIComponent(id)}`,
    { headers: authHeaders() },
  );
  return {
    status: response.status,
    cache: response.headers.get("X-Book-Cache") || "—",
    elapsedMs: Math.round(performance.now() - started),
    body: await response.json(),
  };
}
