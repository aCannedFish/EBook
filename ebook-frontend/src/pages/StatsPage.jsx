import { Button, Input, Space, Tabs, Typography } from "antd";
import { useLoaderData, useSubmit } from "react-router-dom";
import ResourceTable from "../components/ResourceTable";
import { loadStats, setPageSearch, setStatsFilters } from "../data/appStore";
import { requireAuthSnapshot } from "../routes/authRouteHandlers";
import { formatPrice } from "../utils/format";
import { isAdmin } from "../utils/role";

export async function statsLoader() {
  const snapshot = requireAuthSnapshot();
  const stats = await loadStats(true);
  return {
    ...stats,
    user: snapshot.user,
    search: snapshot.searchByPage.stats,
    filters: snapshot.statsFilters
  };
}

export async function statsAction({ request }) {
  requireAuthSnapshot();
  const formData = await request.formData();
  const intent = String(formData.get("intent") || "");

  if (intent === "set-search") {
    setPageSearch("stats", String(formData.get("value") || ""));
    return null;
  }

  if (intent === "set-filters") {
    setStatsFilters({
      from: String(formData.get("from") || ""),
      to: String(formData.get("to") || "")
    });
    await loadStats(true);
    return null;
  }

  return null;
}

function StatsPage({ user, bookSalesStats, userSpendingStats, myPurchaseStats, filters, onFilterChange }) {
  const admin = isAdmin(user);

  const bookColumns = [
    { title: "书名", dataIndex: "title" },
    {
      title: "销量（本）",
      dataIndex: "totalQty",
      align: "right",
      render: (value) => <span className="mono-num">{value}</span>,
      sorter: (a, b) => a.totalQty - b.totalQty
    },
    {
      title: "销售额",
      dataIndex: "totalAmount",
      align: "right",
      render: (value) => <span className="mono-num">{formatPrice(value)}</span>,
      sorter: (a, b) => a.totalAmount - b.totalAmount
    }
  ];

  const spendingColumns = [
    { title: "用户名", dataIndex: "username" },
    {
      title: "购书总本数",
      dataIndex: "totalQty",
      align: "right",
      render: (value) => <span className="mono-num">{value}</span>
    },
    {
      title: "累计消费",
      dataIndex: "totalAmount",
      align: "right",
      render: (value) => <span className="mono-num">{formatPrice(value)}</span>
    }
  ];

  const myColumns = [
    { title: "书名", dataIndex: "title" },
    {
      title: "购买数量",
      dataIndex: "qty",
      align: "right",
      render: (value) => <span className="mono-num">{value}</span>
    },
    {
      title: "金额",
      dataIndex: "amount",
      align: "right",
      render: (value) => <span className="mono-num">{formatPrice(value)}</span>
    }
  ];

  const filterBar = (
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
        {filters.from || filters.to ? (
          <Button size="small" onClick={() => onFilterChange({ from: "", to: "" })}>
            重置
          </Button>
        ) : null}
        <span className="page__hint">不含已取消订单</span>
      </Space>
    </div>
  );

  if (admin) {
    return (
      <section className="page card" aria-label="统计页面">
        <header className="page__header">
          <Typography.Title level={3} className="page__title">数据统计</Typography.Title>
        </header>
        {filterBar}
        <div className="page__section">
          <Tabs
            items={[
              {
                key: "sales",
                label: "热销榜",
                children: (
                  <ResourceTable
                    rowKey="bookId"
                    columns={bookColumns}
                    dataSource={bookSalesStats}
                    emptyText="暂无统计数据"
                  />
                )
              },
              {
                key: "spending",
                label: "消费榜",
                children: (
                  <ResourceTable
                    rowKey="userId"
                    columns={spendingColumns}
                    dataSource={userSpendingStats}
                    emptyText="暂无统计数据"
                  />
                )
              }
            ]}
          />
        </div>
      </section>
    );
  }

  return (
    <section className="page card" aria-label="我的购书统计">
      <header className="page__header">
        <Typography.Title level={3} className="page__title">我的购书统计</Typography.Title>
        <div className="stats-summary">
          <span>总本数 <strong>{myPurchaseStats?.totalQty || 0}</strong></span>
          <span>总金额 <strong>{formatPrice(myPurchaseStats?.totalAmount || 0)}</strong></span>
        </div>
      </header>
      {filterBar}
      <div className="page__section">
        <ResourceTable
          rowKey="bookId"
          columns={myColumns}
          dataSource={myPurchaseStats?.items || []}
          emptyText="暂无统计数据"
        />
      </div>
    </section>
  );
}

export function StatsRoute() {
  const data = useLoaderData();
  const submit = useSubmit();

  return (
    <StatsPage
      {...data}
      onFilterChange={(partial) =>
        submit(
          {
            intent: "set-filters",
            from: partial.from ?? data.filters.from,
            to: partial.to ?? data.filters.to
          },
          { method: "post", navigate: false }
        )
      }
    />
  );
}

export default StatsPage;
