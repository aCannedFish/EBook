import { logout } from "./data/appStore";
import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import { ThemeProvider } from "./theme/ThemeProvider";
import "antd/dist/reset.css";
import "./styles.css";

// 应用启动入口：挂载 React 树并注入深浅色主题与路由能力。
ReactDOM.createRoot(document.getElementById("root")).render(
  <React.StrictMode>
    <ThemeProvider>
      <App />
    </ThemeProvider>
  </React.StrictMode>
);

// Token 失效时统一退出，避免多个页面继续使用已经失效的本地资料快照。
window.addEventListener("ebook:unauthorized", () => {
  logout();
  window.location.replace("/login");
});
