import { Alert, Button, Card, Empty, Spin, Typography } from "antd";
import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import { fetchRecommendedBooks } from "../api/backendApi";
import { getBookById, getSnapshot } from "../data/appStore";
import { resolveBookCover } from "../utils/cover";

let cachedRecs = { userId: null, items: null };

/** 首页“好友在读”推荐栏目。 */
export default function FriendRecommendations() {
  const navigate = useNavigate();
  const userId = getSnapshot().user?.id ?? null;
  const hasCached = cachedRecs.userId === userId && Array.isArray(cachedRecs.items);
  const [items, setItems] = useState(hasCached ? cachedRecs.items : []);
  const [loading, setLoading] = useState(!hasCached);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const cacheValid = cachedRecs.userId === userId && Array.isArray(cachedRecs.items);
    if (revision === 0 && cacheValid) {
      setItems(cachedRecs.items);
      setLoading(false);
      return undefined;
    }
    let active = true;
    setLoading(true);
    fetchRecommendedBooks(8)
      .then((list) => {
        if (active) {
          const normalized = Array.isArray(list) ? list : [];
          cachedRecs = { userId, items: normalized };
          setItems(normalized);
          setError("");
        }
      })
      .catch((failure) => {
        if (active) {
          setError(failure.message || "加载好友推荐失败");
        }
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });
    return () => {
      active = false;
    };
  }, [revision, userId]);

  const handleImageError = (event) => {
    const image = event.currentTarget;
    if (image.dataset.fallbackApplied === "true") {
      return;
    }
    image.dataset.fallbackApplied = "true";
    image.src = "/assets/logo.svg";
  };

  const openBookDetail = (item) => {
    const fullBook = getBookById(item.bookId);
    navigate(`/books/${item.bookId}`, fullBook ? { state: { book: fullBook } } : undefined);
  };

  return (
    <section className="recommend-section" aria-label="好友在读">
      <div className="recommend-section__header">
        <Typography.Title level={4} className="recommend-section__title">
          好友在读
        </Typography.Title>
        <Button size="small" onClick={() => setRevision((value) => value + 1)} loading={loading}>
          刷新
        </Button>
      </div>

      {error ? (
        <Alert
          type="warning"
          showIcon
          message={error}
          action={<Button size="small" onClick={() => setRevision((value) => value + 1)}>重试</Button>}
        />
      ) : loading ? (
        <div className="recommend-section__loading">
          <Spin size="small" />
          <Typography.Text type="secondary">加载中…</Typography.Text>
        </div>
      ) : items.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无好友在读图书" />
      ) : (
        <div className={`compact-book-grid recommend-section__grid${items.length <= 3 ? " compact-book-grid--sparse" : ""}`}>
          {items.map((item) => {
            const cover = resolveBookCover({
              id: item.bookId,
              isbn: item.isbn,
              coverUrl: item.coverUrl
            });
            const friendsLabel = (item.friendUsernames || []).join("、");
            const socialText = `${item.friendPurchaseCount} 位好友已购${friendsLabel ? ` · ${friendsLabel}` : ""}`;
            return (
              <Card
                key={item.bookId}
                hoverable
                size="small"
                className="recommend-card"
                onClick={() => openBookDetail(item)}
              >
                <div className="recommend-card__body">
                  <div className="compact-card__cover-wrap">
                    <img
                      className="recommend-card__cover"
                      src={cover}
                      alt={`${item.title} 封面`}
                      onError={handleImageError}
                    />
                  </div>
                  <div className="recommend-card__info">
                    <Typography.Text strong className="recommend-card__title" title={item.title}>
                      {item.title}
                    </Typography.Text>
                    <Typography.Text type="secondary" className="recommend-card__meta">
                      {item.author ? `${item.author} · ` : ""}{item.category || "综合"}
                    </Typography.Text>
                    <Typography.Text type="secondary" className="recommend-card__friends" title={socialText}>
                      {socialText}
                    </Typography.Text>
                    <div className="recommend-card__footer">
                      <span className="price-display price-display--sm">
                        <span className="price-display__symbol">￥</span>
                        {Number(item.price || 0).toFixed(2)}
                      </span>
                      <Button
                        type="link"
                        size="small"
                        className="recommend-card__link"
                        onClick={(event) => {
                          event.stopPropagation();
                          openBookDetail(item);
                        }}
                      >
                        查看详情
                      </Button>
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
