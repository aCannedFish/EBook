-- 库存沿用书城的 ebook_backend.books。订单中心使用独立 Database。
CREATE DATABASE IF NOT EXISTS ebook_orders CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE ebook_orders;
CREATE TABLE IF NOT EXISTS orders (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no VARCHAR(64) NOT NULL UNIQUE,
    request_id VARCHAR(64) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    username_snapshot VARCHAR(60) NOT NULL,
    items_snapshot JSON NOT NULL,
    total_price INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_orders_user_created (user_id, created_at),
    CHECK (total_price >= 0)
);
CREATE TABLE IF NOT EXISTS order_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    title_snapshot VARCHAR(150) NOT NULL,
    isbn_snapshot VARCHAR(30) NOT NULL,
    qty INT NOT NULL,
    unit_price INT NOT NULL,
    UNIQUE KEY uk_order_book (order_id, book_id),
    CONSTRAINT fk_center_order FOREIGN KEY (order_id) REFERENCES orders(id),
    CHECK (qty > 0 AND unit_price >= 0)
);
-- 迁移已有订单。再次启动只补充未迁移的订单，不覆盖新订单库中的付款状态。
INSERT IGNORE INTO orders (order_no, request_id, user_id, username_snapshot, items_snapshot, total_price, status, created_at)
SELECT o.order_no, CONCAT('legacy-', o.id), o.user_id, u.username,
       JSON_ARRAYAGG(JSON_OBJECT('bookId', b.id, 'title', b.title, 'isbn', b.isbn,
           'qty', i.qty, 'unitPrice', i.unit_price)),
       SUM(i.qty * i.unit_price), o.status, o.created_at
FROM ebook_backend.orders o
JOIN ebook_backend.users u ON u.id = o.user_id
JOIN ebook_backend.order_items i ON i.order_id = o.id
JOIN ebook_backend.books b ON b.id = i.book_id
GROUP BY o.id, o.order_no, o.user_id, u.username, o.status, o.created_at;
-- 通过 legacy 请求编号关联迁入的订单主键，明细行沿用原订单成交价。
INSERT IGNORE INTO order_items (order_id, book_id, title_snapshot, isbn_snapshot, qty, unit_price)
SELECT target.id, i.book_id, b.title, b.isbn, i.qty, i.unit_price
FROM ebook_backend.order_items i
JOIN ebook_backend.orders old_order ON old_order.id = i.order_id
JOIN orders target ON target.request_id = CONCAT('legacy-', old_order.id)
JOIN ebook_backend.books b ON b.id = i.book_id;

USE ebook_backend;
-- 库存参与方每个请求保存一条预留；补偿时读取 items_json 中原先扣减的数量。
CREATE TABLE IF NOT EXISTS stock_reservations (
    request_id VARCHAR(64) PRIMARY KEY,
    status VARCHAR(20) NOT NULL,
    items_json JSON NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
-- 队列状态独立于付款状态。SSE 订阅和刷新均读取这张表中的处理结果。
CREATE TABLE IF NOT EXISTS order_jobs (
    id VARCHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    command_json JSON NOT NULL,
    result_json JSON,
    message VARCHAR(500),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    INDEX idx_jobs_user_created (user_id, created_at)
);
