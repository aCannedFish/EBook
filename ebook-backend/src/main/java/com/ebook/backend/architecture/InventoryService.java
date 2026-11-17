package com.ebook.backend.architecture;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 原书城承担库存中心。条件更新防止超卖，预留记录让 Saga 补偿和重复消费保持幂等。 */
@Service
@Profile("!test")
public class InventoryService {
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final ObjectMapper mapper;
    private final BookCache cache;

    public InventoryService(
            JdbcTemplate db,
            PlatformTransactionManager manager,
            ObjectMapper mapper,
            BookCache cache) {
        this.db = db;
        this.transaction = new TransactionTemplate(manager);
        this.mapper = mapper;
        this.cache = cache;
    }

    public record Request(String requestId, List<OrderCommand.Line> items) {}

    public List<Map<String, Object>> reserve(Request request) {
        return transaction.execute(
                status -> {
                    if (request.items() == null || request.items().isEmpty()) {
                        throw new IllegalArgumentException("订单不能为空");
                    }
                    int inserted =
                            db.update(
                                    "INSERT IGNORE INTO"
                                        + " stock_reservations(request_id,status,items_json) VALUES"
                                        + " (?,'RESERVING','[]')",
                                    request.requestId());
                    Map<String, Object> reservation =
                            db.queryForMap(
                                    "SELECT status,items_json FROM stock_reservations WHERE"
                                            + " request_id=? FOR UPDATE",
                                    request.requestId());
                    if (inserted == 0) {
                        if ("RELEASED".equals(reservation.get("status"))) {
                            throw new IllegalArgumentException("该预留已补偿，请重新提交订单");
                        }
                        return decode(reservation.get("items_json").toString());
                    }
                    List<Map<String, Object>> snapshots = new ArrayList<>();
                    for (OrderCommand.Line line : request.items()) {
                        if (line.qty() < 1 || line.qty() > 4) {
                            throw new IllegalArgumentException("每本书的购买数量需在1至4之间");
                        }
                        List<Map<String, Object>> found =
                                db.queryForList(
                                        "SELECT id AS bookId,title,isbn,price AS"
                                            + " unitPrice,stock_qty AS stockBefore FROM books WHERE"
                                            + " id=? FOR UPDATE",
                                        line.bookId());
                        if (found.isEmpty()) {
                            throw new IllegalArgumentException("图书不存在：" + line.bookId());
                        }
                        Map<String, Object> book = found.getFirst();
                        int changed =
                                db.update(
                                        "UPDATE books SET stock_qty=stock_qty-? WHERE id=? AND"
                                                + " stock_qty>=?",
                                        line.qty(),
                                        line.bookId(),
                                        line.qty());
                        if (changed != 1) {
                            throw new IllegalArgumentException("《" + book.get("title") + "》库存不足");
                        }
                        syncDisplay(line.bookId());
                        cache.invalidate(line.bookId());
                        book.put("qty", line.qty());
                        snapshots.add(book);
                    }
                    db.update(
                            "UPDATE stock_reservations SET status='RESERVED',items_json=? WHERE"
                                    + " request_id=?",
                            encode(snapshots),
                            request.requestId());
                    return snapshots;
                });
    }

    public void release(String requestId) {
        transaction.executeWithoutResult(
                status -> {
                    List<Map<String, Object>> found =
                            db.queryForList(
                                    "SELECT status,items_json FROM stock_reservations WHERE"
                                            + " request_id=? FOR UPDATE",
                                    requestId);
                    if (found.isEmpty() || !"RESERVED".equals(found.getFirst().get("status"))) {
                        return;
                    }
                    for (Map<String, Object> item :
                            decode(found.getFirst().get("items_json").toString())) {
                        long bookId = ((Number) item.get("bookId")).longValue();
                        db.update(
                                "UPDATE books SET stock_qty=stock_qty+? WHERE id=?",
                                item.get("qty"),
                                bookId);
                        syncDisplay(bookId);
                        cache.invalidate(bookId);
                    }
                    db.update(
                            "UPDATE stock_reservations SET status='RELEASED' WHERE request_id=?",
                            requestId);
                });
    }

    public void confirm(String requestId) {
        db.update(
                "UPDATE stock_reservations SET status='CONFIRMED' WHERE request_id=? AND"
                        + " status='RESERVED'",
                requestId);
    }

    public Map<String, Object> describe(String requestId) {
        List<Map<String, Object>> found =
                db.queryForList(
                        "SELECT status,items_json FROM stock_reservations WHERE request_id=?",
                        requestId);
        if (found.isEmpty()) {
            return Map.of("status", "NOT_RESERVED", "items", List.of());
        }
        List<Map<String, Object>> items = decode(found.getFirst().get("items_json").toString());
        for (Map<String, Object> item : items) {
            item.put(
                    "stockAfter",
                    db.queryForObject(
                            "SELECT stock_qty FROM books WHERE id=?",
                            Integer.class,
                            item.get("bookId")));
        }
        return Map.of(
                "database",
                "ebook_backend",
                "status",
                found.getFirst().get("status"),
                "items",
                items);
    }

    private void syncDisplay(long id) {
        db.update(
                "UPDATE books SET stock_type=CASE WHEN stock_qty=0 THEN 'out' WHEN stock_qty<=5"
                    + " THEN 'warn' ELSE 'ok' END, stock_text=CASE WHEN stock_qty=0 THEN '缺货' WHEN"
                    + " stock_qty<=5 THEN '库存紧张' ELSE '有货' END WHERE id=?",
                id);
    }

    private String encode(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("库存预留序列化失败", error);
        }
    }

    private List<Map<String, Object>> decode(String value) {
        try {
            return mapper.readValue(value, new TypeReference<>() {});
        } catch (Exception error) {
            throw new IllegalStateException("库存预留读取失败", error);
        }
    }
}
