import { ShoppingCartOutlined } from "@ant-design/icons";
import { Button } from "antd";
import { Form, useNavigate } from "react-router-dom";
import { isOutOfStock } from "../utils/stock";

// 列表页复用卡片：左图右文的横排构图贴合书籍 3:4 竖版封面比例，避免两侧大面积留白。
function BookCard({ book }) {
  const navigate = useNavigate();
  const outOfStock = isOutOfStock(book);
  const openDetail = () => navigate(`/books/${book.id}`, { state: { book } });

  const handleImageError = (event) => {
    const image = event.currentTarget;
    if (image.dataset.fallbackApplied === "true") {
      return;
    }
    image.dataset.fallbackApplied = "true";
    image.src = "/assets/logo.svg";
  };

  return (
    <article className="book-hcard book-antd-card">
      <div
        className="book-hcard__cover-wrap book-antd-card__cover-stage"
        role="button"
        tabIndex={0}
        aria-label={`查看《${book.title}》详情`}
        onClick={openDetail}
        onKeyDown={(event) => event.key === "Enter" && openDetail()}
      >
        <img
          className="book-hcard__cover"
          src={book.cover}
          alt={`${book.title} 封面`}
          loading="lazy"
          onError={handleImageError}
        />
      </div>

      <div className="book-hcard__body">
        <h3 className="book-hcard__title" title={book.title} onClick={openDetail}>
          {book.title}
        </h3>
        <div className="book-hcard__author" title={`${book.author} · ${book.category}`}>
          {book.author} · {book.category}
        </div>
        <div className="book-hcard__isbn">{book.isbn}</div>

        <div className="book-hcard__meta">
          <span className="price-display">
            <span className="price-display__symbol">￥</span>
            {book.price.toFixed(2)}
          </span>
          <span className={`stock-label stock-label--${book.stockType}`}>
            <span className="stock-label__dot" aria-hidden="true" />
            {book.stockText} · {book.stockQty ?? 0}
          </span>
        </div>

        <div className="book-hcard__actions book-antd-card__actions">
          <Button size="small" block onClick={openDetail}>
            查看详情
          </Button>
          <Form className="book__action-form" method="post">
            <input type="hidden" name="intent" value="add-to-cart" />
            <input type="hidden" name="bookId" value={book.id} />
            <input type="hidden" name="redirectTo" value="/cart" />
            <Button
              size="small"
              block
              type="primary"
              icon={<ShoppingCartOutlined />}
              htmlType="submit"
              disabled={outOfStock}
            >
              {outOfStock ? "已缺货" : "加入购物车"}
            </Button>
          </Form>
        </div>
      </div>
    </article>
  );
}

export default BookCard;
