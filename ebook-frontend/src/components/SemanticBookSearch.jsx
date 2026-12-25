import { CloseCircleOutlined, SearchOutlined } from "@ant-design/icons";
import { Alert, Button, Card, Empty, Input, InputNumber, Select, Space, Spin, Typography } from "antd";
import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { semanticSearchBooks } from "../api/backendApi";
import { getBookById, getSnapshot } from "../data/appStore";
import { resolveBookCover } from "../utils/cover";

let cachedSemantic = {
  userId: null,
  query: "",
  category: undefined,
  maxPrice: null,
  results: null
};

const SAMPLE_PROMPTS = [
  "怎么写好代码让程序更干净更容易维护和改进",
  "想看一本关于分布式系统底层原理的经典技术书",
  "研究宇宙起源黑洞和时空本质的物理科普读物"
];

/** 书城首页“灵感找书”栏目：对接语义搜索与分类/价格筛选。 */
export default function SemanticBookSearch({ categories = [] }) {
  const navigate = useNavigate();
  const userId = getSnapshot().user?.id ?? null;
  const restored = cachedSemantic.userId === userId ? cachedSemantic : null;
  const [query, setQuery] = useState(restored?.query || "");
  const [category, setCategory] = useState(restored?.category);
  const [maxPrice, setMaxPrice] = useState(restored?.maxPrice ?? null);
  const [results, setResults] = useState(restored?.results ?? null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  async function runSearch(nextQuery = query, nextCategory = category, nextMaxPrice = maxPrice) {
    const trimmed = String(nextQuery || "").trim();
    if (!trimmed) {
      setError("请输入想找的内容，例如：怎么写好代码让程序更干净更容易维护和改进");
      return;
    }
    setLoading(true);
    setError("");
    try {
      const items = await semanticSearchBooks({
        query: trimmed,
        category: nextCategory || undefined,
        maxPrice: nextMaxPrice != null && nextMaxPrice !== "" ? Number(nextMaxPrice) : undefined,
        topK: 8
      });
      const normalized = Array.isArray(items) ? items : [];
      cachedSemantic = {
        userId,
        query: trimmed,
        category: nextCategory,
        maxPrice: nextMaxPrice,
        results: normalized
      };
      setResults(normalized);
    } catch (failure) {
      setError(failure.message || "搜索请求失败");
    } finally {
      setLoading(false);
    }
  }

  function clearSearch() {
    cachedSemantic = {
      userId,
      query: "",
      category: undefined,
      maxPrice: null,
      results: null
    };
    setQuery("");
    setCategory(undefined);
    setMaxPrice(null);
    setResults(null);
    setError("");
  }

  const handleImageError = (event) => {
    const image = event.currentTarget;
    if (image.dataset.fallbackApplied === "true") {
      return;
    }
    image.dataset.fallbackApplied = "true";
    image.src = "/assets/logo.svg";
  };

  function openBookDetail(item) {
    const fullBook = getBookById(item.bookId);
    navigate(`/books/${item.bookId}`, fullBook ? { state: { book: fullBook } } : undefined);
  }

  return (
    <section className="semantic-section" aria-label="灵感找书">
      <div className="semantic-section__header">
        <Typography.Title level={4} className="semantic-section__title">
          灵感找书
        </Typography.Title>
        {results !== null ? (
          <Button size="small" icon={<CloseCircleOutlined />} onClick={clearSearch}>
            清除结果
          </Button>
        ) : null}
      </div>

      <div className="semantic-section__controls">
        <Input.Search
          className="semantic-section__input"
          placeholder="用一句话描述你想找的书，例如：如何写出更易维护的代码"
          value={query}
          enterButton={<><SearchOutlined /> 搜索</>}
          loading={loading}
          onChange={(event) => setQuery(event.target.value)}
          onSearch={(value) => runSearch(value)}
        />
        <Space wrap size={8}>
          <Select
            allowClear
            placeholder="分类筛选"
            style={{ width: 126 }}
            value={category}
            options={categories.map((item) => ({ value: item, label: item }))}
            onChange={(value) => {
              setCategory(value);
              if (query.trim() && results !== null) {
                runSearch(query, value, maxPrice);
              }
            }}
          />
          <InputNumber
            min={0}
            max={9999}
            placeholder="最高价格(元)"
            style={{ width: 126 }}
            value={maxPrice}
            onChange={(value) => setMaxPrice(value)}
          />
        </Space>
      </div>

      <div className="semantic-section__samples">
        {SAMPLE_PROMPTS.map((prompt) => (
          <button
            key={prompt}
            type="button"
            className="semantic-section__sample"
            onClick={() => {
              setQuery(prompt);
              runSearch(prompt, category, maxPrice);
            }}
          >
            {prompt}
          </button>
        ))}
      </div>

      {error ? (
        <Alert type="warning" showIcon message={error} className="u-mt-12" />
      ) : loading ? (
        <div className="semantic-section__loading">
          <Spin size="small" />
          <Typography.Text type="secondary">正在搜索…</Typography.Text>
        </div>
      ) : results === null ? null : results.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="未找到符合条件的图书，可调整筛选或描述重试" />
      ) : (
        <div className={`compact-book-grid semantic-section__grid${results.length <= 3 ? " compact-book-grid--sparse" : ""}`}>
          {results.map((item) => {
            const cover = resolveBookCover({
              id: item.bookId,
              isbn: item.isbn,
              coverUrl: item.coverUrl
            });
            const similarityPct = (Number(item.score || 0) * 100).toFixed(1);
            return (
              <Card
                key={item.bookId}
                hoverable
                size="small"
                className="semantic-card"
                onClick={() => openBookDetail(item)}
              >
                <div className="semantic-card__body">
                  <div className="compact-card__cover-wrap">
                    <img
                      className="semantic-card__cover"
                      src={cover}
                      alt={`${item.title} 封面`}
                      onError={handleImageError}
                    />
                  </div>
                  <div className="semantic-card__info">
                    <Typography.Text strong className="semantic-card__title" title={item.title}>
                      {item.title}
                    </Typography.Text>
                    <Typography.Text type="secondary" className="semantic-card__meta">
                      {item.author ? `${item.author} · ` : ""}{item.category || "综合"}
                    </Typography.Text>
                    <Typography.Text type="secondary" className="semantic-card__desc" title={item.description}>
                      {item.description || item.author}
                    </Typography.Text>
                    <div className="semantic-card__footer">
                      <span className="price-display price-display--sm">
                        <span className="price-display__symbol">￥</span>
                        {Number(item.price || 0).toFixed(2)}
                      </span>
                      <span className="semantic-card__score">匹配 {similarityPct}%</span>
                    </div>
                  </div>
                </div>
              </Card>
            );
          })}
        </div>
      )}
    </section>
  );
}
