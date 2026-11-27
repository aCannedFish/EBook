-- 与业务表采用相同字段类型。性能测试使用专用库，重复执行保留已生成的数据。
CREATE DATABASE IF NOT EXISTS ebook_benchmark CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ebook_benchmark.users (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(60) NOT NULL UNIQUE,
    password VARCHAR(128) NOT NULL,
    email VARCHAR(120) NOT NULL UNIQUE,
    signature VARCHAR(200),
    level VARCHAR(30) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE IF NOT EXISTS ebook_benchmark.books (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    title VARCHAR(150) NOT NULL,
    author VARCHAR(100) NOT NULL,
    price INT NOT NULL,
    category VARCHAR(120) NOT NULL,
    publisher VARCHAR(120) NOT NULL,
    isbn VARCHAR(30) NOT NULL UNIQUE,
    format VARCHAR(60) NOT NULL,
    stock_type VARCHAR(50) NOT NULL,
    stock_text VARCHAR(50) NOT NULL,
    stock_qty INT NOT NULL DEFAULT 0,
    cover_url VARCHAR(512),
    description TEXT NOT NULL,
    -- 先按分类等值定位，再扫描价格区间。InnoDB 二级索引还保存图书主键。
    INDEX idx_books_category_price (category, price),
    CHECK (price >= 0 AND stock_qty >= 0)
);
CREATE TABLE IF NOT EXISTS ebook_benchmark.orders (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_no VARCHAR(64) NOT NULL UNIQUE,
    request_id VARCHAR(64) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    -- 保存成交时的用户名和商品明细，订单列表可直接展示当时的资料。
    username_snapshot VARCHAR(60) NOT NULL,
    items_snapshot JSON NOT NULL,
    total_price INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_orders_user_created (user_id, created_at),
    CHECK (total_price >= 0)
);
CREATE TABLE IF NOT EXISTS ebook_benchmark.order_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    title_snapshot VARCHAR(150) NOT NULL,
    isbn_snapshot VARCHAR(30) NOT NULL,
    qty INT NOT NULL,
    unit_price INT NOT NULL,
    UNIQUE KEY uk_order_book (order_id, book_id),
    CONSTRAINT fk_benchmark_order FOREIGN KEY (order_id) REFERENCES orders(id),
    CHECK (qty > 0 AND unit_price >= 0)
);
