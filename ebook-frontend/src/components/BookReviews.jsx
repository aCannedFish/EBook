import { useEffect, useState } from "react";
import { Alert, Button, Form, Input, Rate, Space, Typography } from "antd";
import { request } from "../api/backendApi";

/** 在书籍详情中显示此书的评分和讨论。评分、回复总数由 MongoDB 计算。 */
export default function BookReviews({ bookId }) {
  const base = `/api/v1/books/${encodeURIComponent(bookId)}/reviews`;
  const [data, setData] = useState(null);
  const [revision, setRevision] = useState(0);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [replyId, setReplyId] = useState(null);
  const [form] = Form.useForm();

  useEffect(() => {
    let active = true;
    Promise.all([request(base), request(base + "/statistics")])
      .then(([reviews, stats]) => {
        if (active) {
          setData({ reviews, stats });
          setError("");
        }
      })
      .catch((failure) => { if (active) setError(failure.message); });
    return () => { active = false; };
  }, [base, revision]);

  async function submit(path, values) {
    setBusy(true);
    setError("");
    try {
      await request(path, { method: "POST", body: JSON.stringify(values) });
      if (path === base) form.resetFields();
      else setReplyId(null);
      setRevision((value) => value + 1);
    } catch (failure) {
      setError(failure.message);
    } finally {
      setBusy(false);
    }
  }

  const textRules = [{ required: true, whitespace: true, message: "请输入内容" }];
  return (
    <section className="book-reviews" aria-label="读者评价">
      <div className="book-reviews__header">
        <Typography.Title level={4} className="book-reviews__title">读者评价</Typography.Title>
        {data ? (
          <span className="book-reviews__summary">
            {data.stats.averageRating == null ? "暂无评分" : `平均 ${data.stats.averageRating.toFixed(1)} 分`}
            {" · "}{data.stats.reviewCount} 条评价 · {data.stats.replyCount} 条回复
          </span>
        ) : !error && <span className="book-reviews__summary">正在读取评价…</span>}
      </div>

      {error && (
        <Alert
          type="error"
          showIcon
          message={error}
          style={{ marginBottom: 12 }}
          action={<Button size="small" onClick={() => setRevision(revision + 1)}>刷新</Button>}
        />
      )}

      <div className="book-reviews__grid">
        <div className="book-reviews__list">
          {data?.reviews.length === 0 ? (
            <div className="book-reviews__empty">暂无读者评价，欢迎写下你的阅读体验</div>
          ) : null}
          {data?.reviews.map((review) => (
            <article className="review-item" key={review.id}>
              <div className="review-item__head">
                <span className="review-item__author">{review.author}</span>
                <span className="review-item__rating">{review.rating} 分</span>
              </div>
              <p className="review-item__text">{review.text}</p>
              {review.replies.length > 0 ? (
                <div className="review-item__replies">
                  {review.replies.map((reply, i) => (
                    <div className="review-reply" key={i}>
                      <strong>{reply.author}</strong>：{reply.text}
                    </div>
                  ))}
                </div>
              ) : null}
              {replyId === review.id ? (
                <Form
                  name="book-review-reply"
                  layout="vertical"
                  className="review-item__reply-form"
                  onFinish={(v) => submit(`${base}/${review.id}/replies`, v)}
                >
                  <Form.Item name="text" label="回复内容" rules={textRules}>
                    <Input.TextArea maxLength={2000} rows={2} placeholder="写下你的回复" />
                  </Form.Item>
                  <Space>
                    <Button size="small" type="primary" htmlType="submit" disabled={busy}>发送回复</Button>
                    <Button size="small" disabled={busy} onClick={() => setReplyId(null)}>取消</Button>
                  </Space>
                </Form>
              ) : (
                <Button size="small" type="link" className="review-item__reply-btn" disabled={busy} onClick={() => setReplyId(review.id)}>
                  回复
                </Button>
              )}
            </article>
          ))}
        </div>

        <aside className="book-reviews__composer" aria-label="发表评价">
          <h5 className="book-reviews__composer-title">写一条评价</h5>
          <Form
            name="book-review"
            form={form}
            layout="vertical"
            initialValues={{ rating: 5 }}
            onFinish={(v) => submit(base, v)}
          >
            <Form.Item name="rating" label="评分">
              <Rate allowClear={false} />
            </Form.Item>
            <Form.Item name="text" label="评价内容" rules={textRules}>
              <Input.TextArea maxLength={2000} rows={4} placeholder="分享这本书带给你的收获或阅读感受" />
            </Form.Item>
            <Button htmlType="submit" type="primary" block disabled={busy}>
              发表评价
            </Button>
          </Form>
        </aside>
      </div>
    </section>
  );
}
