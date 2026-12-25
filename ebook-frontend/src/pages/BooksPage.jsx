import { Alert, Button, Empty, Select, Space, Typography } from "antd";
import { useEffect, useMemo, useState } from "react";
import BookCard from "../components/BookCard";
import FriendRecommendations from "../components/FriendRecommendations";
import SemanticBookSearch from "../components/SemanticBookSearch";
import { redirect, useActionData, useLoaderData, useSearchParams } from "react-router-dom";
import { addToCart, ensureBooksLoaded, getSnapshot, loadCatalogBooks, setPageSearch } from "../data/appStore";
import { requireAuthSnapshot } from "../routes/authRouteHandlers";
import { getApiErrorMessage } from "../utils/apiError";
import { buildBookEntry, normalize } from "../utils/bookSearch";

const SORT_OPTIONS = [
  { value: "title", label: "书名拼音" },
  { value: "price-asc", label: "价格从低到高" },
  { value: "price-desc", label: "价格从高到低" },
  { value: "category-price", label: "按分类，同类低价优先" }
];

/** 从网址读取排序方式，浏览器后退或刷新时能回到同一顺序。 */
export async function booksLoader({ request }) {
  requireAuthSnapshot();
  const requested = new URL(request.url).searchParams.get("sort");
  const sort = SORT_OPTIONS.find((option) => option.value === requested)?.value || "title";
  const books = await loadCatalogBooks(sort);
  return { books, sort, search: requireAuthSnapshot().searchByPage.books };
}

export async function booksAction({ request }) {
  requireAuthSnapshot();
  const formData = await request.formData();
  const intent = String(formData.get("intent") || "");

  if (intent === "set-search") {
    setPageSearch("books", String(formData.get("value") || ""));
    return null;
  }

  if (intent === "add-to-cart") {
    const bookId = String(formData.get("bookId") || "");
    if (bookId) {
      try {
        await addToCart(bookId);
      } catch (error) {
        await ensureBooksLoaded(true);
        return {
          status: "error",
          message: getApiErrorMessage(error, "加入购物车失败，请检查库存。")
        };
      }
    }
    throw redirect(String(formData.get("redirectTo") || "/cart"));
  }

  return null;
}

const ALPHABET = [..."ABCDEFGHIJKLMNOPQRSTUVWXYZ", "#"];
let cachedBooksFilter = { userId: null, category: "", letter: "" };

// 书城主页：关键词、分类和拼音首字母三种筛选可以叠加。
function BooksPage({
  books,
  search,
  sort,
  actionError
}) {
  const [, setSearchParams] = useSearchParams();
  const userId = getSnapshot().user?.id ?? null;
  const restoredFilter = cachedBooksFilter.userId === userId ? cachedBooksFilter : null;
  const [category, setCategory] = useState(restoredFilter?.category || "");

  // 分类集合完全由当前书目生成：管理员新增一个分类后，这里会自动多一个标签。
  const categories = useMemo(() => {
    const seen = new Set(books.map((book) => book.category).filter(Boolean));
    return [...seen].sort((left, right) => left.localeCompare(right, "zh-Hans-CN"));
  }, [books]);

  // 预先算好拼音全文、首字母和排序键，避免每次输入都重复转换。
  const entries = useMemo(
    () => books.map((book) => ({ book, ...buildBookEntry(book) })),
    [books]
  );

  const keyword = normalize(search);
  const filteredByText = useMemo(
    () => entries.filter(({ book, text }) => {
      if (category && book.category !== category) {
        return false;
      }
      return !keyword || text.includes(keyword);
    }),
    [entries, category, keyword]
  );

  // 右侧字母表只统计当前分类与搜索条件下有书的字母，空字母置灰。
  const letterCounts = useMemo(
    () => filteredByText.reduce((counts, entry) => {
      counts[entry.initial] = (counts[entry.initial] || 0) + 1;
      return counts;
    }, {}),
    [filteredByText]
  );

  const [letter, setLetter] = useState(restoredFilter?.letter || "");

  useEffect(() => {
    cachedBooksFilter = { userId, category, letter };
  }, [userId, category, letter]);

  // 切换分类后原来选中的字母可能已经没有书，自动回到全部。
  useEffect(() => {
    if (letter && !letterCounts[letter]) {
      setLetter("");
    }
  }, [letter, letterCounts]);

  // 价格和分类已由数据库在分页前排好。拼音顺序使用本页生成的书名拼音。
  const filteredBooks = useMemo(() => {
    const matches = filteredByText.filter((entry) => !letter || entry.initial === letter);
    if (sort === "title") {
      matches.sort((left, right) => left.sortKey.localeCompare(right.sortKey));
    }
    return matches.map((entry) => entry.book);
  }, [filteredByText, letter, sort]);

  /** 只改网址中的排序参数，保留当前搜索和分类筛选。 */
  function changeSort(value) {
    setSearchParams((params) => {
      if (value === "title") {
        params.delete("sort");
      } else {
        params.set("sort", value);
      }
      return params;
    });
  }

  // 共享壳层（DashboardLayout）已经上移到受保护父路由，
  // 当前页面只保留内容主体。
  return (
    <section className="page card" aria-label="书籍列表页面">
      {actionError ? (
        <div className="page__toolbar">
          <Alert type="error" showIcon message={actionError} />
        </div>
      ) : null}

      <SemanticBookSearch categories={categories} />

      <FriendRecommendations />

      <section className="catalog-section" aria-label="全部书目">
        <header className="catalog-section__header">
          <Space size={10} align="baseline">
            <Typography.Title level={4} className="catalog-section__title">全部书目</Typography.Title>
            <span className="page__count">{filteredBooks.length} 本</span>
          </Space>
          <Space size={8} align="center">
            <label htmlFor="catalog-sort" className="catalog-section__sort-label">排序</label>
            <Select
              id="catalog-sort"
              size="small"
              style={{ width: 172 }}
              value={sort}
              options={SORT_OPTIONS}
              onChange={changeSort}
            />
          </Space>
        </header>

        <div className="book-filter">
          <span className="book-filter__label">分类</span>
          <Space size={[6, 6]} wrap>
            <button
              type="button"
              className={`book-filter__btn${!category ? " book-filter__btn--active" : ""}`}
              aria-pressed={!category}
              onClick={() => setCategory("")}
            >
              全部
            </button>
            {categories.map((item) => {
              const active = category === item;
              return (
                <button
                  key={item}
                  type="button"
                  className={`book-filter__btn${active ? " book-filter__btn--active" : ""}`}
                  aria-pressed={active}
                  onClick={() => setCategory(active ? "" : item)}
                >
                  {item}
                </button>
              );
            })}
            {letter ? (
              <button
                type="button"
                className="book-filter__btn book-filter__btn--active"
                onClick={() => setLetter("")}
              >
                首字母 {letter} ×
              </button>
            ) : null}
          </Space>
        </div>

        <div className="book-layout">
          {filteredBooks.length === 0 ? (
            <div className="book-empty-state">
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="未找到符合当前筛选条件的图书">
                <Button size="small" onClick={() => { setCategory(""); setLetter(""); }}>
                  重置筛选
                </Button>
              </Empty>
            </div>
          ) : (
            <div
              aria-label="书籍卡片列表"
              className={`book-catalog-grid${filteredBooks.length <= 2 ? " book-catalog-grid--sparse" : ""}`}
            >
              {filteredBooks.map((book) => (
                <BookCard key={book.id} book={book} />
              ))}
            </div>
          )}
          <nav className="book-alphabet" aria-label="按拼音首字母筛选">
            {ALPHABET.map((item) => {
              const count = letterCounts[item] || 0;
              const active = letter === item;
              return (
                <button
                  key={item}
                  type="button"
                  className={`book-alphabet__letter${active ? " book-alphabet__letter--active" : ""}`}
                  disabled={count === 0}
                  aria-pressed={active}
                  aria-label={active ? `取消 ${item} 筛选` : `筛选以 ${item} 开头的书`}
                  onClick={() => setLetter(active ? "" : item)}
                >
                  {item}
                </button>
              );
            })}
          </nav>
        </div>
      </section>
    </section>
  );
}

export function BooksRoute() {
  const data = useLoaderData();
  const actionData = useActionData();
  const actionError = actionData?.status === "error" ? actionData.message : null;

  return (
    <BooksPage
      books={data.books}
      search={data.search}
      sort={data.sort}
      actionError={actionError}
    />
  );
}

export default BooksPage;
