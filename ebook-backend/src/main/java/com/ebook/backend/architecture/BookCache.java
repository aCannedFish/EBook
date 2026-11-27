package com.ebook.backend.architecture;

import com.ebook.backend.dto.BookResponse;
import com.ebook.backend.exception.ResourceNotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** Cache-Aside：读缓存、未命中查库、写回。空值短暂缓存，写操作在数据库提交后删除缓存。 */
@Component
public class BookCache {
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final AtomicLong databaseLoads = new AtomicLong();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong nullHits = new AtomicLong();

    /** 装配 Redis、书目 DTO 编解码器及启用开关。计数器记录当前后端实例的详情读取情况。 */
    public BookCache(
            StringRedisTemplate redis,
            ObjectMapper mapper,
            @Value("${app.cache.enabled:true}") boolean enabled) {
        this.redis = redis;
        this.mapper = mapper;
        this.enabled = enabled;
    }

    /** 返回详情 DTO 与数据来源，控制器将 source 写入 X-Book-Cache 响应头。 */
    public record Read(BookResponse book, String source) {}

    /** 按图书 id 查询 Redis。键缺失时调用 loader 查库，并对正常结果和缺失记录使用不同 TTL。 */
    public Read read(Long id, Supplier<BookResponse> loader) {
        if (!enabled) {
            return new Read(loader.get(), "DISABLED");
        }
        String value = redis.opsForValue().get(key(id));
        // Redis 返回的字符串 null 表示该书曾经查无记录；键缺失则继续查库。
        if ("null".equals(value)) {
            nullHits.incrementAndGet();
            throw new ResourceNotFoundException("book not found: " + id + " (cached null)");
        }
        if (value != null) {
            hits.incrementAndGet();
            try {
                return new Read(mapper.readValue(value, BookResponse.class), "HIT");
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("缓存书目格式错误", error);
            }
        }
        databaseLoads.incrementAndGet();
        try {
            BookResponse book = loader.get();
            redis.opsForValue()
                    .set(key(id), mapper.writeValueAsString(book), Duration.ofMinutes(5));
            return new Read(book, "MISS");
        } catch (ResourceNotFoundException missing) {
            redis.opsForValue().set(key(id), "null", Duration.ofSeconds(30));
            throw missing;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法序列化书目缓存", error);
        }
    }

    /** 在数据库提交后删除对应详情键。调用处没有活动事务时直接删除。 */
    public void invalidate(Long id) {
        if (!enabled) {
            return;
        }
        // 把删除推迟到本地事务提交后，避免读请求在提交前重新缓存旧库存。
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        /** 事务已提交，此时删除该书的缓存，下次查询将加载最新记录。 */
                        @Override
                        public void afterCommit() {
                            redis.delete(key(id));
                        }
                    });
        } else {
            redis.delete(key(id));
        }
    }

    /** 返回本实例的详情查库次数、有效值和空值命中次数，供压测前后比较。 */
    public Map<String, Object> metrics() {
        return Map.of(
                "enabled",
                enabled,
                "databaseLoads",
                databaseLoads.get(),
                "hits",
                hits.get(),
                "nullHits",
                nullHits.get(),
                "nullTtlSeconds",
                30);
    }

    /** 把书目主键映射到 Redis 的 ebook:book: 命名空间。 */
    private String key(Long id) {
        return "ebook:book:" + id;
    }
}
