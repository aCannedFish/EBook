import {
  AppstoreOutlined,
  AuditOutlined,
  BarChartOutlined,
  ControlOutlined,
  MessageOutlined,
  PieChartOutlined,
  ProfileOutlined,
  ReadOutlined,
  SearchOutlined,
  ShoppingCartOutlined,
  TeamOutlined,
  UserOutlined
} from "@ant-design/icons";
import { Avatar, Input, Layout, Menu } from "antd";
import { useEffect, useLayoutEffect, useRef } from "react";
import { useLocation, useNavigate, useNavigationType } from "react-router-dom";
import ThemeToggleButton from "./ThemeToggleButton";

const scrollPositionByPath = new Map();

export function clearSavedScrollPositions() {
  scrollPositionByPath.clear();
}

function DashboardLayout({
  children,
  username,
  isAdmin,
  level,
  searchPlaceholder,
  searchValue,
  onSearchChange
}) {
  const location = useLocation();
  const navigate = useNavigate();
  const navigationType = useNavigationType();
  const contentRef = useRef(null);
  const currentPathRef = useRef(location.pathname);
  const prevPathRef = useRef(location.pathname);
  const prevUserRef = useRef(username);

  useEffect(() => {
    if (prevUserRef.current !== username) {
      scrollPositionByPath.clear();
      prevUserRef.current = username;
    }
  }, [username]);

  useEffect(() => {
    const el = contentRef.current;
    if (!el) return undefined;
    const handleScroll = () => {
      scrollPositionByPath.set(currentPathRef.current, el.scrollTop);
    };
    el.addEventListener("scroll", handleScroll, { passive: true });
    return () => el.removeEventListener("scroll", handleScroll);
  }, []);

  useLayoutEffect(() => {
    const el = contentRef.current;
    const prevPath = prevPathRef.current;
    prevPathRef.current = location.pathname;
    currentPathRef.current = location.pathname;
    if (!el) return undefined;

    const returningFromBookDetail =
      location.pathname === "/books" && /^\/books\/[^/]+$/.test(prevPath);
    const shouldRestore = returningFromBookDetail || navigationType === "POP";

    if (shouldRestore && scrollPositionByPath.has(location.pathname)) {
      const saved = scrollPositionByPath.get(location.pathname) || 0;
      el.scrollTop = saved;
      const frame = requestAnimationFrame(() => {
        if (currentPathRef.current === location.pathname && contentRef.current) {
          contentRef.current.scrollTop = saved;
        }
      });
      return () => cancelAnimationFrame(frame);
    }

    el.scrollTop = 0;
    return undefined;
  }, [location.pathname, navigationType]);

  const customerItems = [
    { key: "/books", icon: <ReadOutlined />, label: "书城" },
    { key: "/cart", icon: <ShoppingCartOutlined />, label: "购物车" },
    { key: "/orders", icon: <ProfileOutlined />, label: "我的订单" },
    { key: "/stats", icon: <PieChartOutlined />, label: "购书统计" },
    { key: "/assistant", icon: <MessageOutlined />, label: "客服助手" }
  ];

  const adminItems = [
    { key: "/books", icon: <ReadOutlined />, label: "书城浏览" },
    { key: "/admin/books", icon: <AppstoreOutlined />, label: "书籍管理" },
    { key: "/admin/users", icon: <TeamOutlined />, label: "用户管理" },
    { key: "/orders", icon: <ProfileOutlined />, label: "我的订单" },
    { key: "/admin/orders", icon: <AuditOutlined />, label: "全部订单" },
    { key: "/stats", icon: <BarChartOutlined />, label: "数据统计" },
    { key: "/assistant", icon: <MessageOutlined />, label: "客服助手" },
    { key: "/admin/operations", icon: <ControlOutlined />, label: "系统运维" }
  ];

  const roleLabel = isAdmin ? "管理员" : level || "普通用户";
  const isUserPage = location.pathname.startsWith("/user");

  const menuItems = isAdmin ? adminItems : customerItems;
  const selectedKey = isUserPage
    ? null
    : isAdmin && location.pathname.startsWith("/contract")
      ? "/admin/operations"
      : menuItems.find((item) => location.pathname.startsWith(item.key))?.key || "/books";

  return (
    <Layout className="antd-shell">
      <Layout.Sider width={204} className="antd-shell__sider">
        <div
          className="antd-shell__brand"
          role="button"
          tabIndex={0}
          onClick={() => navigate("/books")}
          onKeyDown={(event) => event.key === "Enter" && navigate("/books")}
        >
          <img src="/assets/logo.svg" alt="EBookStore Logo" width="26" height="26" />
          <span className="antd-shell__brand-name">EBookStore</span>
        </div>
        <Menu
          mode="inline"
          selectedKeys={selectedKey ? [selectedKey] : []}
          items={menuItems}
          onClick={({ key }) => {
            if (key === location.pathname) {
              contentRef.current?.scrollTo({ top: 0, behavior: "smooth" });
            } else {
              navigate(key);
            }
          }}
        />
        <div className="antd-shell__footer">
          <div
            className={`antd-shell__user${isUserPage ? " antd-shell__user--active" : ""}`}
            role="button"
            tabIndex={0}
            aria-current={isUserPage ? "page" : undefined}
            title={`${username} · ${roleLabel}`}
            onClick={() => navigate("/user")}
            onKeyDown={(event) => event.key === "Enter" && navigate("/user")}
          >
            <Avatar size={34} shape="square" icon={<UserOutlined />} className="antd-shell__avatar" />
            <div className="antd-shell__user-info">
              <div className="antd-shell__username" title={username}>{username}</div>
              <div className="antd-shell__role">{roleLabel}</div>
            </div>
          </div>
        </div>
      </Layout.Sider>
      <Layout className="antd-shell__main">
        <Layout.Header className="antd-shell__header">
          <Input
            allowClear
            className="antd-shell__search"
            prefix={<SearchOutlined />}
            placeholder={searchPlaceholder}
            value={searchValue}
            onChange={(event) => onSearchChange(event.target.value)}
          />
          <ThemeToggleButton />
        </Layout.Header>
        <Layout.Content ref={contentRef} className="antd-shell__content">
          {children}
        </Layout.Content>
      </Layout>
    </Layout>
  );
}

export default DashboardLayout;
