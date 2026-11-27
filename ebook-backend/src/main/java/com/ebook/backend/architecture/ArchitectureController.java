package com.ebook.backend.architecture;

import com.ebook.backend.security.CurrentUser;

import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** 管理员运维接口读取真实缓存计数、库存预留和 MySQL 执行计划，供调试与课程验证。 */
@RestController
@RequestMapping("/api/admin/architecture")
@Profile("!test")
public class ArchitectureController {
    private final CurrentUser identity;
    private final BookCache cache;
    private final BookLimiter limiter;
    private final JdbcTemplate db;
    private final InventoryService inventory;
    private final OrderCenterClient orders;
    private final OrderEvents events;

    /** 注入运行检查所需的库存、订单、缓存和数据库查询组件。 */
    public ArchitectureController(
            CurrentUser identity,
            BookCache cache,
            BookLimiter limiter,
            JdbcTemplate db,
            InventoryService inventory,
            OrderCenterClient orders,
            OrderEvents events) {
        this.identity = identity;
        this.cache = cache;
        this.limiter = limiter;
        this.db = db;
        this.inventory = inventory;
        this.orders = orders;
        this.events = events;
    }

    /** 校验管理员身份，返回缓存计数、详情限流配置和业务库名称。 */
    @GetMapping
    public Map<String, Object> state() {
        identity.adminId(null);
        return Map.of(
                "cache",
                cache.metrics(),
                "limiter",
                limiter.rule(),
                "topic",
                "order-events",
                "inventoryDatabase",
                "ebook_backend",
                "orderDatabase",
                "ebook_orders");
    }

    /** 删除指定图书的 Redis 详情键，用于从冷缓存开始重复演示。 */
    @DeleteMapping("/cache/{id}")
    public ResponseEntity<Void> invalidate(@PathVariable Long id) {
        identity.adminId(null);
        cache.invalidate(id);
        return ResponseEntity.noContent().build();
    }

    /** 以排队编号关联任务行、库存预留及订单库记录，供正常和异常流程对比。 */
    @GetMapping("/orders/{id}")
    public Map<String, Object> order(@PathVariable String id) {
        identity.adminId(null);
        return Map.of(
                "job",
                events.job(id),
                "inventory",
                inventory.describe(id),
                "orderDatabase",
                "ebook_orders",
                "orders",
                orders.byRequest(id));
    }

    /** 顺序执行测试库建表和造数脚本，更新统计信息，返回真实行数、执行计划和查询结果。 */
    @PostMapping("/benchmark")
    public synchronized Map<String, Object> benchmark() throws Exception {
        identity.adminId(null);
        for (String name : new String[] {"benchmark-schema.sql", "benchmark-data.sql"}) {
            String sql = new ClassPathResource(name).getContentAsString(StandardCharsets.UTF_8);
            sql = sql.replaceAll("(?m)^--.*$", "");
            for (String statement : sql.split(";")) {
                if (!statement.isBlank()) {
                    db.execute(statement);
                }
            }
        }
        // 造数后更新优化器统计信息；下方对同一条 SELECT 分别取计划和实际结果。
        db.queryForList("ANALYZE TABLE ebook_benchmark.books");
        String query =
                "SELECT id, category, price FROM ebook_benchmark.books WHERE category='计算机' AND"
                        + " price BETWEEN 50 AND 100 ORDER BY price, id LIMIT 20";
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("database", "ebook_benchmark");
        result.put(
                "bookCount",
                db.queryForObject("SELECT COUNT(*) FROM ebook_benchmark.books", Long.class));
        result.put("index", "idx_books_category_price(category, price)");
        result.put("query", query);
        result.put("explain", db.queryForList("EXPLAIN " + query));
        result.put("rows", db.queryForList(query));
        return result;
    }
}
