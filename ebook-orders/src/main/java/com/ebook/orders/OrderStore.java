package com.ebook.orders;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

/** 订单库的本地事务。昵称、书名、ISBN、成交单价保存为快照，查询订单不跨库联表。 */
@Service
public class OrderStore {
    private static final Logger LOG = LoggerFactory.getLogger(OrderStore.class);
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final ObjectMapper mapper;

    /** 使用订单库连接和事务管理器写入订单，使用 ObjectMapper 读写成交快照。 */
    public OrderStore(JdbcTemplate db, PlatformTransactionManager manager, ObjectMapper mapper) {
        this.db = db;
        this.transaction = new TransactionTemplate(manager);
        this.mapper = mapper;
    }

    /** 在订单库本地事务中写入订单主表和全部明细。总价取各行成交单价乘数量之和。 */
    public Map<String, Object> create(
            SagaOrders.Command command, List<Map<String, Object>> snapshots) {
        return transaction.execute(
                status -> {
                    List<Map<String, Object>> old = byRequest(command.requestId());
                    if (!old.isEmpty()) {
                        return old.getFirst();
                    }
                    int total =
                            snapshots.stream()
                                    .mapToInt(
                                            item -> number(item, "qty") * number(item, "unitPrice"))
                                    .sum();
                    String orderNo = "ORD-" + command.requestId();
                    db.update(
                            "INSERT INTO"
                                + " orders(order_no,request_id,user_id,username_snapshot,items_snapshot,total_price,status)"
                                + " VALUES (?,?,?,?,?,?,'pending')",
                            orderNo,
                            command.requestId(),
                            command.userId(),
                            command.username(),
                            json(snapshots),
                            total);
                    LOG.info(
                            "[{}] ORDER_INSERT database=ebook_orders total={}",
                            command.requestId(),
                            total);
                    // 主表 INSERT 已执行，事务尚未提交。在这里抛异常可同时观察订单回滚与跨库库存补偿。
                    if (command.simulateFailure()) {
                        LOG.error(
                                "[{}] SIMULATED RuntimeException after order insert; local"
                                    + " transaction rolls back",
                                command.requestId());
                        throw new RuntimeException("模拟订单入库异常");
                    }
                    Long orderId =
                            db.queryForObject(
                                    "SELECT id FROM orders WHERE request_id=?",
                                    Long.class,
                                    command.requestId());
                    // 主表快照和各商品行取自同一次库存 RPC，在同一事务中保存成交单价。
                    for (Map<String, Object> item : snapshots) {
                        db.update(
                                "INSERT INTO"
                                    + " order_items(order_id,book_id,title_snapshot,isbn_snapshot,qty,unit_price)"
                                    + " VALUES (?,?,?,?,?,?)",
                                orderId,
                                item.get("bookId"),
                                item.get("title"),
                                item.get("isbn"),
                                item.get("qty"),
                                item.get("unitPrice"));
                    }
                    return byRequest(command.requestId()).getFirst();
                });
    }

    /** 按创建时间和主键倒序读取订单。传入 userId 时仅返回该用户的记录。 */
    public List<Map<String, Object>> list(Long userId) {
        return userId == null
                ? query("SELECT * FROM orders ORDER BY created_at DESC,id DESC")
                : query(
                        "SELECT * FROM orders WHERE user_id=? ORDER BY created_at DESC,id DESC",
                        userId);
    }

    /** 使用唯一 request_id 查找已提交订单，供消费去重与验收时核对订单数量。 */
    public List<Map<String, Object>> byRequest(String requestId) {
        return query("SELECT * FROM orders WHERE request_id=?", requestId);
    }

    /** 按订单号与用户主键更新允许的业务状态，随后重新读取订单快照。 */
    public Map<String, Object> update(String orderNo, Long userId, String status) {
        if (!List.of("pending", "paid", "cancelled").contains(status)) {
            throw new IllegalArgumentException("订单状态无效");
        }
        if (db.update(
                        "UPDATE orders SET status=? WHERE order_no=? AND user_id=?",
                        status,
                        orderNo,
                        userId)
                != 1) {
            throw new IllegalArgumentException("订单不存在");
        }
        return query("SELECT * FROM orders WHERE order_no=?", orderNo).getFirst();
    }

    /** 将 JDBC 查询行映射为书城 API 的订单字段，用户名和商品明细取自成交快照。 */
    private List<Map<String, Object>> query(String sql, Object... arguments) {
        return db.query(
                sql,
                (row, index) ->
                        Map.of(
                                "id",
                                row.getString("order_no"),
                                "requestId",
                                row.getString("request_id"),
                                "userId",
                                row.getLong("user_id"),
                                "username",
                                row.getString("username_snapshot"),
                                "items",
                                items(row.getString("items_snapshot")),
                                "totalPrice",
                                row.getInt("total_price"),
                                "status",
                                row.getString("status"),
                                "createdAt",
                                row.getTimestamp("created_at").toLocalDateTime().toString()),
                arguments);
    }

    /** 按明细列表的泛型类型解析 items_snapshot，保留图书身份、数量与成交价格。 */
    private List<Map<String, Object>> items(String json) {
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception error) {
            throw new IllegalStateException("订单快照读取失败", error);
        }
    }

    /** 把库存返回的明细列表序列化为订单主表的 JSON 快照。 */
    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("订单快照写入失败", error);
        }
    }

    /** 读取快照中的数值字段，用于以整数元计算订单合计。 */
    private int number(Map<String, Object> item, String field) {
        return ((Number) item.get(field)).intValue();
    }
}
