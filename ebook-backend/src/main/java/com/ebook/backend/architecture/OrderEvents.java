package com.ebook.backend.architecture;

import com.ebook.backend.dto.OrderResponse;
import com.ebook.backend.repository.CartItemRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/** Kafka 生产、幂等消费与 SSE 状态回调；排队信息落库，客户端晚订阅也能读取最终状态。 */
@Service
@Profile("!test")
public class OrderEvents {
    private static final Logger LOG = LoggerFactory.getLogger(OrderEvents.class);
    private final KafkaTemplate<String, String> kafka;
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final OrderCenterClient center;
    private final CartItemRepository carts;
    private final TransactionTemplate transaction;
    private final long delay;
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> listeners =
            new ConcurrentHashMap<>();

    /** 装配书城的 Kafka 生产者、任务库和订单中心客户端。delay 的单位为毫秒，在消费者线程中使用。 */
    public OrderEvents(
            KafkaTemplate<String, String> kafka,
            JdbcTemplate db,
            ObjectMapper mapper,
            OrderCenterClient center,
            CartItemRepository carts,
            PlatformTransactionManager manager,
            @Value("${app.orders.consumer-delay-ms}") long delay) {
        this.kafka = kafka;
        this.db = db;
        this.mapper = mapper;
        this.center = center;
        this.carts = carts;
        this.transaction = new TransactionTemplate(manager);
        this.delay = delay;
    }

    /** 把 command 序列化为 JSON 并保存排队记录。发送确认成功后返回请求编号和 SSE 地址。 */
    public Map<String, Object> submit(OrderCommand command) {
        String json = json(command);
        db.update(
                "INSERT INTO order_jobs(id,user_id,status,command_json,message) VALUES"
                        + " (?,?,'QUEUED',?,'订单已排队')",
                command.requestId(),
                command.userId(),
                json);
        try {
            // 此处等待 broker 的发送确认。耗时的扣库存和建单在监听器中执行。
            kafka.send("order-events", command.requestId(), json).get(5, TimeUnit.SECONDS);
            LOG.info("[{}] KAFKA_PRODUCED topic=order-events", command.requestId());
        } catch (Exception error) {
            finish(command.requestId(), "FAILED", null, "订单队列暂时不可用");
            throw new IllegalStateException("订单队列暂时不可用", error);
        }
        return Map.of(
                "id",
                command.requestId(),
                "status",
                "QUEUED",
                "streamUrl",
                "/api/orders/" + command.requestId() + "/stream",
                "acceptedAt",
                Instant.now().toString());
    }

    /** 处理 order-events 中的一条 JSON 消息。按请求编号推进任务状态，调用订单中心，再通知订阅该订单的页面。 */
    @KafkaListener(topics = "order-events")
    public void consume(String json) throws Exception {
        OrderCommand command = mapper.readValue(json, OrderCommand.class);
        String id = command.requestId();
        // 终态不符合 UPDATE 条件，重复投递时在调用订单中心之前返回。
        if (db.update(
                        "UPDATE order_jobs SET status='PROCESSING',message='正在处理库存和订单' WHERE id=?"
                                + " AND status IN ('QUEUED','PROCESSING')",
                        id)
                == 0) {
            return;
        }
        LOG.info("[{}] KAFKA_CONSUMED topic=order-events", id);
        publish(id);
        try {
            Thread.sleep(delay);
            OrderResponse order = center.place(command);
            if (command.fromCart()) {
                clearPurchasedItems(command);
            }
            finish(id, "SUCCEEDED", order, "下单成功");
        } catch (Exception error) {
            LOG.error("[{}] ORDER_FAILED {}", id, error.getMessage());
            finish(id, "FAILED", null, "下单失败，请查看库存与处理记录");
        }
    }

    /** 用一个本地事务逐项扣除本次已购买的购物车数量，保留提交后新增的数量。 */
    private void clearPurchasedItems(OrderCommand command) {
        transaction.executeWithoutResult(
                status -> {
                    for (OrderCommand.Line line : command.items()) {
                        carts.findByUserIdAndBookId(command.userId(), line.bookId())
                                .ifPresent(
                                        item -> {
                                            // 排队期间购物车可能增加了同一本书，结算时保留超出原订单的数量。
                                            if (item.getQty() <= line.qty()) {
                                                carts.delete(item);
                                            } else {
                                                item.setQty(item.getQty() - line.qty());
                                                carts.save(item);
                                            }
                                        });
                    }
                });
    }

    /** 按 id 保存终态、业务结果和提示文字。写入后通知在线订阅者，稍后订阅的页面也能读到该结果。 */
    private void finish(String id, String state, Object result, String message) {
        db.update(
                "UPDATE order_jobs SET status=?,result_json=?,message=? WHERE id=?",
                state,
                result == null ? null : json(result),
                message,
                id);
        publish(id);
    }

    /** 按排队编号查询状态快照、结果和时间戳。未知编号交由资源异常处理器返回 404。 */
    public Map<String, Object> job(String id) {
        List<Map<String, Object>> found =
                db.queryForList(
                        "SELECT id,user_id AS userId,status,message,CAST(result_json AS CHAR) AS"
                            + " result,created_at AS createdAt,updated_at AS updatedAt FROM"
                            + " order_jobs WHERE id=?",
                        id);
        if (found.isEmpty()) {
            throw new com.ebook.backend.exception.ResourceNotFoundException("排队订单不存在：" + id);
        }
        return found.getFirst();
    }

    /** 为 id 注册一个有效期为 120 秒的 SSE 连接，先发送数据库中的当前状态，并在连接结束时移除订阅者。 */
    public SseEmitter stream(String id) {
        SseEmitter emitter = new SseEmitter(120_000L);
        listeners.computeIfAbsent(id, ignored -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove =
                () -> listeners.getOrDefault(id, new CopyOnWriteArrayList<>()).remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        // 注册清理回调后发送当前快照，晚订阅的页面也能收到已落库的终态。
        emitter.onError(error -> remove.run());
        send(id, emitter);
        return emitter;
    }

    /** 遍历同一排队编号下的所有连接，逐个发送最新任务快照。 */
    private void publish(String id) {
        for (SseEmitter emitter : listeners.getOrDefault(id, new CopyOnWriteArrayList<>())) {
            send(id, emitter);
        }
    }

    /** 从任务表读取当前状态。处理中发送 status，成功或失败时发送 result 并结束连接。 */
    private void send(String id, SseEmitter emitter) {
        Map<String, Object> state = job(id);
        boolean terminal = List.of("SUCCEEDED", "FAILED").contains(state.get("status"));
        try {
            emitter.send(SseEmitter.event().name(terminal ? "result" : "status").data(state));
            if (terminal) {
                emitter.complete();
            }
        } catch (IOException | IllegalStateException error) {
            emitter.completeWithError(error);
        }
    }

    /** 使用与 HTTP 接口一致的 ObjectMapper 编码订单消息和结果，将编码失败包装为业务侧异常。 */
    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("订单消息序列化失败", error);
        }
    }

    @Configuration
    @Profile("!test")
    static class Topics {
        /** 用 NewTopic 声明 order-events，配置一个分区和一个副本，供本机单节点 Kafka 使用。 */
        @Bean
        NewTopic orderEventsTopic() {
            return new NewTopic("order-events", 1, (short) 1);
        }
    }
}
