"use strict";

/** 操作当前 EBook 的运维页面，直接截取原图，并记录同一请求的 HTTP 和 SSE 证据。 */
const { createRequire } = require("node:module");
const fs = require("node:fs/promises");
const path = require("node:path");
const crypto = require("node:crypto");
const runtime = createRequire(
  process.env.CODEX_NODE_PACKAGES + "/package.json",
);
const { chromium } = runtime("playwright-core");
const root = process.cwd();
const backend = "http://127.0.0.1:8080";
const captures = [];

async function save(homework, name, value) {
  const directory = path.join(root, `docs/assignments/hw${homework}`);
  await fs.mkdir(directory, { recursive: true });
  await fs.writeFile(
    path.join(directory, name),
    JSON.stringify(value, null, 2),
  );
}

async function screenshot(page, selector, homework, name) {
  const relative = `docs/assignments/hw${homework}/screenshots/${name}.png`;
  const absolute = path.join(root, relative);
  await fs.mkdir(path.dirname(absolute), { recursive: true });
  await page.locator(selector).screenshot({ path: absolute });
  captures.push({
    file: relative,
    url: page.url(),
    capturedAt: new Date().toISOString(),
    sha256: crypto
      .createHash("sha256")
      .update(await fs.readFile(absolute))
      .digest("hex"),
  });
  console.log("真实截图：", relative);
}

async function api(method, route, token) {
  const start = performance.now();
  const response = await fetch(backend + route, {
    method,
    headers: { Authorization: "Bearer " + token },
  });
  const body = await response.json();
  return {
    method,
    path: route,
    status: response.status,
    authorizationPresent: true,
    elapsedMs: Math.round(performance.now() - start),
    headers: Object.fromEntries(response.headers),
    body,
  };
}

/** 另开一个真实 SSE 订阅观察同一订单，保留服务端原始帧，不修改前端请求或响应。 */
async function observe(id, token) {
  const response = await fetch(`${backend}/api/orders/${id}/stream`, {
    headers: { Authorization: "Bearer " + token, Accept: "text/event-stream" },
  });
  const decoder = new TextDecoder();
  const reader = response.body.getReader();
  const events = [];
  let raw = "";
  let buffer = "";
  const started = performance.now();
  try {
    while (true) {
      const { value, done } = await reader.read();
      const text = decoder.decode(value, { stream: !done });
      raw += text;
      buffer += text.replace(/\r\n/g, "\n");
      let end;
      while ((end = buffer.indexOf("\n\n")) >= 0) {
        const frame = buffer.slice(0, end).split("\n");
        buffer = buffer.slice(end + 2);
        const data = frame
          .filter((line) => line.startsWith("data:"))
          .map((line) => line.slice(5).trim())
          .join("\n");
        if (data) {
          const event = JSON.parse(data);
          events.push({
            event: frame
              .find((line) => line.startsWith("event:"))
              ?.slice(6)
              .trim(),
            elapsedMs: Math.round(performance.now() - started),
            data: event,
          });
          if (["SUCCEEDED", "FAILED"].includes(event.status)) {
            return {
              method: "GET",
              path: `/api/orders/${id}/stream`,
              status: response.status,
              contentType: response.headers.get("content-type"),
              raw,
              events,
            };
          }
        }
      }
      if (done) throw new Error("SSE 在终态前结束");
    }
  } finally {
    await reader.cancel().catch(() => {});
  }
}

async function main() {
  const browser = await chromium.launch({
    executablePath: process.env.BOOKSTORE_CHROMIUM,
    headless: true,
    chromiumSandbox: true,
  });
  try {
    const page = await browser.newPage({
      viewport: { width: 1000, height: 1100 },
    });
    const pageErrors = [];
    page.on("pageerror", (error) => pageErrors.push(error.message));
    await page.goto("http://127.0.0.1:5173/login");
    await page.locator("#username").fill("admin");
    await page.locator("#password").fill("admin123");
    await page.locator("button[type=submit]").first().click();
    await page.waitForURL("**/books");
    const token = await page.evaluate(() =>
      localStorage.getItem("ebook-access-token"),
    );
    await page.goto("http://127.0.0.1:5173/admin/operations");
    await page.getByText("订单处理", { exact: true }).waitFor();
    const fixture = JSON.parse(
      await fs.readFile("docs/assignments/hw5/fixture.json", "utf8"),
    );
    await page.locator(".order-operations .ant-select").click();
    await page.locator(".ant-select-dropdown input").count();
    await page
      .locator(".order-operations .ant-select input")
      .fill("架构课程验证图书");
    await page
      .locator(".ant-select-item-option")
      .filter({ hasText: "架构课程验证图书" })
      .click();

    async function place(fail) {
      const promise = page.waitForResponse(
        (response) =>
          response.url().endsWith("/api/orders") &&
          response.request().method() === "POST",
      );
      const start = performance.now();
      await page
        .getByRole("button", {
          name: fail ? "模拟入库失败" : "正常下单",
          exact: true,
        })
        .click();
      const response = await promise;
      const body = await response.json();
      const accepted = {
        method: "POST",
        path: "/api/orders",
        status: response.status(),
        authorizationPresent: true,
        elapsedMs: Math.round(performance.now() - start),
        headers: response.headers(),
        body,
      };
      if (accepted.status !== 202) throw new Error("未返回真实202");
      const observing = observe(body.id, token);
      await page.locator(".order-accepted").waitFor();
      accepted.requestBody = response.request().postDataJSON();
      if (!fail) await screenshot(page, ".order-accepted", 5, "accepted");
      const stream = await observing;
      await page.waitForFunction(
        (count) =>
          document.querySelectorAll(".saga-proof .ant-table-wrapper").length >=
          count,
        fail ? 2 : 1,
      );
      const proof = await api(
        "GET",
        `/api/admin/architecture/orders/${body.id}`,
        token,
      );
      if (!fail)
        await screenshot(
          page,
          ".order-pushed-event:last-child",
          5,
          "pushed-result",
        );
      return { accepted, stream, proof };
    }

    const normal = await place(false);
    const failed = await place(true);
    if (
      normal.stream.events.at(-1).data.status !== "SUCCEEDED" ||
      failed.stream.events.at(-1).data.status !== "FAILED"
    ) {
      throw new Error("正常或异常SSE结果不符");
    }
    if (
      failed.proof.body.inventory.status !== "RELEASED" ||
      failed.proof.body.orders.length !== 0
    ) {
      throw new Error("订单异常未完成库存补偿");
    }
    await save(5, "flow.json", normal);
    await save(6, "transactions.json", { normal, exception: failed });
    await screenshot(page, ".saga-proof", 6, "rollback");

    let phase = "";
    const responses = { cache: [], pressure: [] };
    page.on("response", (response) => {
      const current = phase;
      if (!current || !/\/api\/v1\/books\/\d+$/.test(response.url())) return;
      responses[current].push(
        (async () => ({
          method: "GET",
          path: new URL(response.url()).pathname,
          status: response.status(),
          headers: response.headers(),
          body: await response.json(),
        }))(),
      );
    });
    const before = await api("GET", "/api/admin/architecture", token);
    phase = "cache";
    await page.getByRole("button", { name: "检查缓存", exact: true }).click();
    await page.locator(".cache-result").waitFor();
    phase = "";
    const after = await api("GET", "/api/admin/architecture", token);
    await save(7, "cache.json", {
      before,
      requests: await Promise.all(responses.cache),
      after,
    });
    await screenshot(page, ".cache-operations", 7, "cache");
    phase = "pressure";
    await page
      .getByRole("button", { name: "并发请求40次", exact: true })
      .click();
    await page.locator(".pressure-result").waitFor();
    phase = "";
    const pressure = await Promise.all(responses.pressure);
    const counts = pressure.reduce(
      (all, result) => ({
        ...all,
        [result.status]: (all[result.status] || 0) + 1,
      }),
      {},
    );
    if (!counts[429] || pressure.length !== 40)
      throw new Error("并发压测没有触发429");
    await save(7, "pressure.json", {
      concurrency: 40,
      counts,
      responses: pressure,
    });
    await screenshot(page, ".cache-operations", 7, "rate-limit");
    const explainResponse = page.waitForResponse(
      (response) =>
        response.url().endsWith("/benchmark") &&
        response.request().method() === "POST",
    );
    await page
      .getByRole("button", { name: "生成10万书目并分析", exact: true })
      .click();
    const response = await explainResponse;
    const body = await response.json();
    await page.locator(".benchmark-result").waitFor();
    if (
      body.bookCount !== 100000 ||
      !body.explain[0].Extra.includes("Using index")
    )
      throw new Error("执行计划没有使用覆盖索引");
    await save(8, "explain.json", {
      method: "POST",
      path: "/api/admin/architecture/benchmark",
      status: response.status(),
      body,
    });
    await screenshot(page, ".database-operations", 8, "explain");

    const ids = [normal.accepted.body.id, failed.accepted.body.id];
    for (const [file, homework, target] of [
      ["orders-server.log", 6, "saga.log"],
      ["bookstore-server.log", 5, "kafka.log"],
    ]) {
      const text = (await fs.readFile(path.join(root, ".logs", file), "utf8"))
        .split("\n")
        .filter((line) => ids.some((id) => line.includes(`[${id}]`)))
        .join("\n");
      await fs.mkdir(path.join(root, `docs/assignments/hw${homework}/logs`), {
        recursive: true,
      });
      await fs.writeFile(
        path.join(root, `docs/assignments/hw${homework}/logs/${target}`),
        text + "\n",
      );
    }
    if (pageErrors.length) throw new Error(pageErrors.join("; "));
    await fs.writeFile(
      "docs/assignments/architecture-captures.json",
      JSON.stringify(
        {
          captureMethod: "Playwright Chromium locator.screenshot",
          processing: "none",
          screenshots: captures,
          fixtureBookId: fixture.bookId,
          pageErrors,
        },
        null,
        2,
      ),
    );
    console.log("作业5至8真实页面截图与同次请求证据已保存。", counts);
  } finally {
    await browser.close();
  }
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
