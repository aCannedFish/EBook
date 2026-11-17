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

    public BookCache(
            StringRedisTemplate redis,
            ObjectMapper mapper,
            @Value("${app.cache.enabled:true}") boolean enabled) {
        this.redis = redis;
        this.mapper = mapper;
        this.enabled = enabled;
    }

    public record Read(BookResponse book, String source) {}

    public Read read(Long id, Supplier<BookResponse> loader) {
        if (!enabled) {
            return new Read(loader.get(), "DISABLED");
        }
        String value = redis.opsForValue().get(key(id));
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

    public void invalidate(Long id) {
        if (!enabled) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            redis.delete(key(id));
                        }
                    });
        } else {
            redis.delete(key(id));
        }
    }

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

    private String key(Long id) {
        return "ebook:book:" + id;
    }
}
