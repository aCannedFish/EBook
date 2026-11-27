"use strict";

/** 用专用课程账号验证原购物车经 Kafka 下单后，订单页与统计页能够读取同一结果。 */
const { createRequire } = require("node:module");
const fs = require("node:fs/promises");
const runtime = createRequire(
  process.env.CODEX_NODE_PACKAGES + "/package.json",
);
const { chromium } = runtime("playwright-core");

// 沿普通顾客的页面顺序验证，使用同一个排队编号匹配最终订单。
(async () => {
  const username = "CourseCheckout568";
  const password = "course-demo-568";
  const registered = await fetch(
    "http://127.0.0.1:8080/api/v1/users/register",
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        username,
        password,
        email: "course-checkout568@example.test",
      }),
    },
  );
  if (![201, 400].includes(registered.status))
    throw new Error("课程账号无法准备");
  const fixture = JSON.parse(
    await fs.readFile("docs/assignments/hw5/fixture.json", "utf8"),
  );
  const browser = await chromium.launch({
    executablePath: process.env.BOOKSTORE_CHROMIUM,
    headless: true,
    chromiumSandbox: true,
  });
  try {
    const page = await browser.newPage({
      viewport: { width: 1280, height: 1000 },
    });
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.goto("http://127.0.0.1:5173/login");
    await page.locator("#username").fill(username);
    await page.locator("#password").fill(password);
    await page.locator("button[type=submit]").first().click();
    await page.waitForURL("**/books");
    // 使用浏览器当前登录身份准备购物车，结算和后续页面跳转均由真实按钮触发。
    const userId = await page.evaluate(async (bookId) => {
      const headers = {
        "Content-Type": "application/json",
        Authorization: "Bearer " + localStorage.getItem("ebook-access-token"),
      };
      const me = await (await fetch("/api/v1/users/me", { headers })).json();
      const added = await fetch(`/api/v1/cart/${me.id}/items`, {
        method: "POST",
        headers,
        body: JSON.stringify({ bookId, qty: 1 }),
      });
      if (!added.ok) throw new Error("课程账号加入购物车失败");
      return me.id;
    }, fixture.bookId);
    await page.goto("http://127.0.0.1:5173/cart");
    await page.getByRole("button", { name: /^结\s*算$/ }).click();
    await page.waitForURL("**/checkout/*");
    const queueId = new URL(page.url()).pathname.split("/").at(-1);
    await page
      .getByText("下单成功", { exact: true })
      .waitFor({ timeout: 30000 });
    await page.getByRole("button", { name: "查看订单", exact: true }).click();
    await page.waitForURL("**/orders");
    await page.getByText("ORD-" + queueId, { exact: true }).waitFor();
    await page.getByText("架构课程验证图书", { exact: true }).first().waitFor();
    await page.goto("http://127.0.0.1:5173/stats");
    await page.getByText("架构课程验证图书", { exact: true }).first().waitFor();
    if (errors.length) throw new Error(errors.join("; "));
    await fs.writeFile(
      "docs/assignments/hw5/customer-flow.json",
      JSON.stringify(
        {
          userId,
          queueId,
          cartCheckout: true,
          orderVisible: true,
          statisticsVisible: true,
          pageErrors: errors,
        },
        null,
        2,
      ),
    );
    console.log("原购物车、异步进度、订单列表与购书统计联通验证通过。");
  } finally {
    await browser.close();
  }
})().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
