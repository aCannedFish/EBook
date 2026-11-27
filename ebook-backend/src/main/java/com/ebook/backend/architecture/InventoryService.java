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

    /** 绑定库存库的 JDBC 与本地事务，将预留快照交给 ObjectMapper，并在库存变化时清除详情缓存。 */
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

    /** 库存参与方需要的 RPC 字段。requestId 用于去重，items 列出图书及数量。 */
    public record Request(String requestId, List<OrderCommand.Line> items) {}

    /** 在一个库存事务中锁定预留记录与图书、逐项扣减并保存成交快照。同编号重试可读取已保存的预留。 */
    public List<Map<String, Object>> reserve(Request request) {
        return transaction.execute(
                status -> {
                    if (request.items() == null || request.items().isEmpty()) {
                        throw new IllegalArgumentException("订单不能为空");
                    }
                    // 预留表主键是请求编号。插入结果区分首次请求与同一消息的重放。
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
                        // 持锁读取的数量已保存为 stockBefore。条件扣减成功后才把明细加入预留快照。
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

    /** 锁定 requestId 对应预留，将其中各行的 qty 加回实际库存，再标记 RELEASED。 */
    public void release(String requestId) {
        transaction.executeWithoutResult(
                status -> {
                    List<Map<String, Object>> found =
                            db.queryForList(
                                    "SELECT status,items_json FROM stock_reservations WHERE"
                                            + " request_id=? FOR UPDATE",
                                    requestId);
                    // 锁住预留记录后检查状态，同一条补偿回调最多一次进入加回库存的循环。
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

    /** 仅把指定编号的 RESERVED 更新为 CONFIRMED，重复确认不改变库存。 */
    public void confirm(String requestId) {
        db.update(
                "UPDATE stock_reservations SET status='CONFIRMED' WHERE request_id=? AND"
                        + " status='RESERVED'",
                requestId);
    }

    /** 从预留 JSON 取得扣减前快照，逐本读取当前库存作为 stockAfter，供管理员核对补偿。 */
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
            // 扣减前的值来自预留快照；stockAfter 在管理员查询时从 books 读取。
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

    /** 根据更新后的 stock_qty 同步图书的库存标签，沿用书城的缺货和低库存阈值。 */
    private void syncDisplay(long id) {
        db.update(
                "UPDATE books SET stock_type=CASE WHEN stock_qty=0 THEN 'out' WHEN stock_qty<=5"
                    + " THEN 'warn' ELSE 'ok' END, stock_text=CASE WHEN stock_qty=0 THEN '缺货' WHEN"
                    + " stock_qty<=5 THEN '库存紧张' ELSE '有货' END WHERE id=?",
                id);
    }

    /** 把预留明细序列化为可写入 MySQL JSON 列的文本。 */
    private String encode(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("库存预留序列化失败", error);
        }
    }

    /** 把已保存的 JSON 还原为明细列表，供重复预留、补偿及状态查询共用。 */
    private List<Map<String, Object>> decode(String value) {
        try {
            return mapper.readValue(value, new TypeReference<>() {});
        } catch (Exception error) {
            throw new IllegalStateException("库存预留读取失败", error);
        }
    }
}
