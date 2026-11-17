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

    public record Line(Long bookId, int qty) {}

    public record Command(
            String requestId,
            Long userId,
            String username,
            List<Line> items,
            boolean simulateFailure,
            boolean fromCart) {}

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
                    @Override
                    public void configure() {
                        errorHandler(defaultErrorHandler().maximumRedeliveries(0));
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

    @SuppressWarnings("unchecked")
    public Map<String, Object> place(Command command) {
        List<Map<String, Object>> old = store.byRequest(command.requestId());
        if (!old.isEmpty()) {
            return old.getFirst();
        }
        return producer.requestBody("direct:place-order", command, Map.class);
    }

    @Override
    public void close() throws Exception {
        producer.stop();
        context.stop();
    }
}
