import { Button, Input, Space, Typography } from "antd";
import { Link, redirect, useLoaderData, useSubmit } from "react-router-dom";
import ResourceTable from "../components/ResourceTable";
import RowActions from "../components/RowActions";
import StatusTag from "../components/StatusTag";
import {
  addToCart,
  ensureBooksLoaded,
  ensureOrdersLoaded,
  setOrderFilters,
  setPageSearch,
  updateOrderStatus
} from "../data/appStore";
import { requireAdminSnapshot, requireAuthSnapshot } from "../routes/authRouteHandlers";
import { formatDateTime } from "../utils/format";

/** 按当前用户身份加载个人订单，携带当前日期与书名筛选条件。 */
export async function ordersLoader() {
  requireAuthSnapshot();
  await ensureBooksLoaded();
  await ensureOrdersLoaded(true, { adminView: false });
  const snapshot = requireAuthSnapshot();
  return {
    books: snapshot.books,
    orders: snapshot.orders,
    search: snapshot.searchByPage.orders,
    filters: snapshot.orderFilters,
    adminView: false
  };
}

/** 核验管理员身份后加载全站订单，并打开用户列。 */
export async function adminOrdersLoader() {
  requireAdminSnapshot();
  await ensureBooksLoaded();
  await ensureOrdersLoaded(true, { adminView: true });
  const snapshot = requireAdminSnapshot();
  return {
    books: snapshot.books,
    orders: snapshot.orders,
    search: snapshot.searchByPage.adminOrders,
    filters: snapshot.orderFilters,
    adminView: true
  };
}

/** 读取表单 intent，分发订单状态更新、再次购买或筛选条件变更。 */
async function handleOrdersAction(request, pageKey) {
  requireAuthSnapshot();
  const formData = await request.formData();
  const intent = String(formData.get("intent") || "");

  if (intent === "set-search") {
    setPageSearch(pageKey, String(formData.get("value") || ""));
    return null;
  }

  if (intent === "set-filters") {
    setOrderFilters({
      from: String(formData.get("from") || ""),
      to: String(formData.get("to") || ""),
      bookTitle: String(formData.get("bookTitle") || "")
    });
    await ensureOrdersLoaded(true, { adminView: pageKey === "adminOrders" });
    return null;
  }

  if (intent === "update-status") {
    const orderId = String(formData.get("orderId") || "");
    const userId = Number(formData.get("userId") || formData.get("ownerId") || 0);
    const status = String(formData.get("status") || "");
    const snapshot = requireAuthSnapshot();
    const targetUserId = userId || snapshot.user.id;
    if (orderId && ["pending", "paid", "cancelled"].includes(status)) {
      await updateOrderStatus(orderId, status, targetUserId);
    }
    return null;
  }

  if (intent === "buy-again") {
    const bookId = String(formData.get("bookId") || "");
    if (bookId) {
      await addToCart(bookId);
    }
    throw redirect(String(formData.get("redirectTo") || "/books"));
  }

  return null;
}

/** 将个人订单页表单交给共用处理函数，使用个人页面的搜索状态。 */
export async function ordersAction({ request }) {
  return handleOrdersAction(request, "orders");
}

/** 将管理页表单传入共用处理函数，保留全站订单视图。 */
export async function adminOrdersAction({ request }) {
  return handleOrdersAction(request, "adminOrders");
}

// 订单状态映射表：把内部状态值和展示文案、样式类集中管理，避免 JSX 中到处写条件分支。
const statusMeta = {
  pending: { label: "待付款", color: "orange" },
  paid: { label: "已付款", color: "green" },
  cancelled: { label: "已取消", color: "red" }
};

// 订单页：按结算批次展示订单，同一单内多本书合并为一行并汇总总价。
function OrdersPage({
  books,
  orders,
  search,
  filters,
  adminView,
  onUpdateOrderStatus,
  onBuyAgain,
  onFilterChange
}) {
  const keyword = search.trim().toLowerCase();
  const rows = orders
    .map((order) => {
      const items = (order.items || [])
        .map((item) => {
          // 订单保存的书名和 ISBN 优先用于展示，使改名后的历史订单仍可识别。
          const current = books.find((entry) => entry.id === item.bookId);
          const book = item.title ? { ...current, title: item.title, isbn: item.isbn } : current;
          if (!book) {
            return null;
          }
          return {
            ...item,
            book,
            lineTotal: item.qty * item.unitPrice
          };
        })
        .filter(Boolean);

      if (items.length === 0) {
        return null;
      }

      return {
        ...order,
        items,
        total: order.totalPrice || items.reduce((sum, item) => sum + item.lineTotal, 0)
      };
    })
    .filter(Boolean)
    .filter((row) => {
      if (!keyword) {
        return true;
      }

      const bookTitles = row.items.map((item) => item.book.title).join(" ");
      return `${row.id} ${bookTitles}`.toLowerCase().includes(keyword);
    });

  const columns = [
    {
      title: "订单号",
      dataIndex: "id",
      width: 156,
      ellipsis: { showTitle: true },
      render: (value) => <span className="order-id" title={value}>{value}</span>
    },
    ...(adminView
      ? [{
          title: "用户",
          dataIndex: "username",
          width: 88,
          ellipsis: { showTitle: true },
          render: (value, row) => value || `用户#${row.userId}`
        }]
      : []),
    {
      title: "下单时间",
      dataIndex: "createdAt",
      width: 134,
      render: (value) => <span className="mono-num">{formatDateTime(value)}</span>
    },
    {
      title: "状态",
      dataIndex: "status",
      width: 78,
      render: (status) => <StatusTag status={status} metaMap={statusMeta} />
    },
    {
      title: "商品明细",
      dataIndex: "items",
      render: (items) => (
        <div className="order-items">
          {items.map((item) => (
            <div key={`${item.bookId}-${item.qty}`} className="order-items__line">
              <Link className="link" to={`/books/${item.bookId}`} state={{ book: item.book }}>
                {item.book.title}
              </Link>
              <span className="order-items__meta">
                ×{item.qty} · ￥{Number(item.unitPrice).toFixed(2)}
              </span>
            </div>
          ))}
        </div>
      )
    },
    {
      title: "订单总价",
      dataIndex: "total",
      width: 88,
      align: "right",
      render: (value) => (
        <span className="price-display price-display--sm">
          <span className="price-display__symbol">￥</span>
          {Number(value).toFixed(2)}
        </span>
      )
    },
    {
      title: "操作",
      dataIndex: "action",
      width: 118,
      align: "right",
      render: (_, row) => {
        const actions = [
          {
            key: `cancel-${row.id}`,
            label: "取消",
            danger: true,
            hidden: row.status !== "pending",
            onClick: () => onUpdateOrderStatus(row.id, "cancelled", row.userId)
          },
          {
            key: `pay-${row.id}`,
            label: "付款",
            type: "primary",
            hidden: row.status !== "pending",
            onClick: () => onUpdateOrderStatus(row.id, "paid", row.userId)
          },
          {
            key: `view-${row.id}`,
            label: "查看",
            hidden: row.status !== "paid"
          }
        ];

        if (row.status === "cancelled") {
          row.items.forEach((item) => {
            actions.push({
              key: `again-${row.id}-${item.bookId}`,
              label: `再次购买：${item.book.title}`,
              onClick: () => onBuyAgain(item.bookId)
            });
          });
        }

        return <RowActions actions={actions} />;
      }
    }
  ];

  return (
    <section className="page card" aria-label="订单页面">
      <header className="page__header">
        <Typography.Title level={3} className="page__title">
          {adminView ? "全部订单" : "我的订单"}
        </Typography.Title>
        <span className="page__count">{rows.length} 单</span>
      </header>

      <div className="page__toolbar">
        <Space wrap size={10} align="center">
          <label className="filter-date-group">
            <span>从</span>
            <Input
              size="small"
              type="date"
              value={filters.from || ""}
              onChange={(event) => onFilterChange({ from: event.target.value })}
            />
          </label>
          <label className="filter-date-group">
            <span>至</span>
            <Input
              size="small"
              type="date"
              value={filters.to || ""}
              onChange={(event) => onFilterChange({ to: event.target.value })}
            />
          </label>
          <Input
            size="small"
            allowClear
            placeholder="按书名过滤"
            value={filters.bookTitle || ""}
            onChange={(event) => onFilterChange({ bookTitle: event.target.value })}
            style={{ width: 200 }}
          />
          {filters.from || filters.to || filters.bookTitle ? (
            <Button size="small" onClick={() => onFilterChange({ from: "", to: "", bookTitle: "" })}>
              重置
            </Button>
          ) : null}
        </Space>
      </div>

      <section className="page__section orders" aria-label="订单列表">
        <ResourceTable
          rowKey="id"
          dataSource={rows}
          columns={columns}
          tableLayout="fixed"
          emptyText="暂无订单记录"
        />
      </section>
    </section>
  );
}

/** 将个人订单的操作与筛选提交给路由 action。 */
export function OrdersRoute() {
  const data = useLoaderData();
  const submit = useSubmit();

  return (
    <OrdersPage
      {...data}
      onUpdateOrderStatus={(orderId, status, ownerId) =>
        submit({ intent: "update-status", orderId, status, ownerId }, { method: "post", action: "/orders", navigate: false })
      }
      onBuyAgain={(bookId) => submit({ intent: "buy-again", bookId, redirectTo: "/books" }, { method: "post", action: "/orders" })}
      onFilterChange={(partial) =>
        submit(
          {
            intent: "set-filters",
            from: partial.from ?? data.filters.from,
            to: partial.to ?? data.filters.to,
            bookTitle: partial.bookTitle ?? data.filters.bookTitle
          },
          { method: "post", navigate: false }
        )
      }
    />
  );
}

/** 将管理员操作提交到管理路由，更新状态时携带所属用户编号。 */
export function AdminOrdersRoute() {
  const data = useLoaderData();
  const submit = useSubmit();

  return (
    <OrdersPage
      {...data}
      onUpdateOrderStatus={(orderId, status, ownerId) =>
        submit({ intent: "update-status", orderId, status, ownerId }, { method: "post", action: "/admin/orders", navigate: false })
      }
      onBuyAgain={(bookId) => submit({ intent: "buy-again", bookId, redirectTo: "/books" }, { method: "post", action: "/admin/orders" })}
      onFilterChange={(partial) =>
        submit(
          {
            intent: "set-filters",
            from: partial.from ?? data.filters.from,
            to: partial.to ?? data.filters.to,
            bookTitle: partial.bookTitle ?? data.filters.bookTitle
          },
          { method: "post", navigate: false }
        )
      }
    />
  );
}

export default OrdersPage;
