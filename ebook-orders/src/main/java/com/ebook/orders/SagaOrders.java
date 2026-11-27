package com.ebook.orders;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.SagaPropagation;
import org.apache.camel.saga.InMemorySagaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/** Camel Saga 编排真实库存 RPC 和订单库事务，失败时由框架触发幂等补偿接口。 */
@Service
public class SagaOrders implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(SagaOrders.class);
    private final CamelContext context;
    private final ProducerTemplate producer;
    private final RestClient inventory;
    private final OrderStore store;

    /** 库存 RPC 的商品行，传递书目主键与购买数量。 */
    public record Line(Long bookId, int qty) {}

    /** 订单中心收到的下单命令，包含书城确认的用户身份、请求编号、购买明细和故障开关。 */
    public record Command(
            String requestId,
            Long userId,
            String username,
            List<Line> items,
            boolean simulateFailure,
            boolean fromCart) {}

    /** 创建带服务凭证的库存客户端，并在 Camel 上注册主路由、预留、补偿和确认路由。 */
    public SagaOrders(
            OrderStore store,
            @Value("${app.inventory.url}") String url,
            @Value("${app.internal.key}") String key)
            throws Exception {
        this.store = store;
        inventory =
                RestClient.builder().baseUrl(url).defaultHeader("X-EBook-Service-Key", key).build();
        context = new DefaultCamelContext();
        context.addService(new InMemorySagaService());
        context.addRoutes(
                new RouteBuilder() {
                    /** 定义 Saga 的执行顺序及回调，把库存 RPC 返回的成交快照传给订单本地事务。 */
                    @Override
                    public void configure() {
                        errorHandler(defaultErrorHandler().maximumRedeliveries(0));
                        // 新 Saga 用请求编号关联库存回调。库存步骤返回后，下一步才写订单库。
                        from("direct:place-order")
                                .routeId("ebook-order-saga")
                                .saga()
                                .propagation(SagaPropagation.REQUIRES_NEW)
                                .process(
                                        exchange ->
                                                exchange.getMessage()
                                                        .setHeader(
                                                                "requestId",
                                                                exchange.getMessage()
                                                                        .getBody(Command.class)
                                                                        .requestId()))
                                .to("direct:reserve-inventory")
                                .process(
                                        exchange -> {
                                            Command command =
                                                    exchange.getMessage().getBody(Command.class);
                                            @SuppressWarnings("unchecked")
                                            List<Map<String, Object>> snapshots =
                                                    exchange.getProperty("snapshots", List.class);
                                            exchange.getMessage()
                                                    .setBody(store.create(command, snapshots));
                                        });
                        // 预留路由加入上层 Saga。option 把请求编号传入完成或补偿回调的 header。
                        from("direct:reserve-inventory")
                                .routeId("ebook-reserve-inventory")
                                .saga()
                                .propagation(SagaPropagation.SUPPORTS)
                                .option("requestId", header("requestId"))
                                .compensation("direct:restore-inventory")
                                .completion("direct:confirm-inventory")
                                .process(
                                        exchange -> {
                                            Command command =
                                                    exchange.getMessage().getBody(Command.class);
                                            List<Map<String, Object>> snapshots =
                                                    inventory
                                                            .post()
                                                            .uri("/internal/inventory/reserve")
                                                            .body(command)
                                                            .retrieve()
                                                            .body(
                                                                    new ParameterizedTypeReference<>() {});
                                            exchange.setProperty("snapshots", snapshots);
                                            LOG.info(
                                                    "[{}] RESERVE_OK RPC={} database=ebook_backend",
                                                    command.requestId(),
                                                    url);
                                        });
                        // 订单本地事务抛出异常后，框架回调 release，按预留数量补回库存。
                        from("direct:restore-inventory")
                                .routeId("ebook-compensate-inventory")
                                .process(
                                        exchange -> {
                                            String id =
                                                    exchange.getMessage()
                                                            .getHeader("requestId", String.class);
                                            inventory
                                                    .post()
                                                    .uri("/internal/inventory/{id}/release", id)
                                                    .retrieve()
                                                    .toBodilessEntity();
                                            LOG.info("[{}] COMPENSATE_OK inventory restored", id);
                                        });
                        from("direct:confirm-inventory")
                                .routeId("ebook-confirm-inventory")
                                .process(
                                        exchange -> {
                                            String id =
                                                    exchange.getMessage()
                                                            .getHeader("requestId", String.class);
                                            inventory
                                                    .post()
                                                    .uri("/internal/inventory/{id}/confirm", id)
                                                    .retrieve()
                                                    .toBodilessEntity();
                                            LOG.info(
                                                    "[{}] COMPLETE_OK order and inventory"
                                                        + " committed",
                                                    id);
                                        });
                    }
                });
        context.start();
        producer = context.createProducerTemplate();
    }

    /** 先查 requestId 对应的已提交订单，首次处理时同步进入 direct:place-order 并返回订单结果。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> place(Command command) {
        List<Map<String, Object>> old = store.byRequest(command.requestId());
        if (!old.isEmpty()) {
            return old.getFirst();
        }
        return producer.requestBody("direct:place-order", command, Map.class);
    }

    /** 先关闭请求模板，再停止 Camel 上下文及其路由。 */
    @Override
    public void close() throws Exception {
        producer.stop();
        context.stop();
    }
}
