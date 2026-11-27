package com.ebook.backend.controller;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.ebook.backend.architecture.BookCache;
import com.ebook.backend.architecture.BookLimiter;
import com.ebook.backend.dto.BookPageResponse;
import com.ebook.backend.dto.BookResponse;
import com.ebook.backend.dto.BookUpsertRequest;
import com.ebook.backend.dto.StockUpdateRequest;
import com.ebook.backend.security.CurrentUser;
import com.ebook.backend.service.BookService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/** 原书城的图书资源接口：同一接口承担页面读写、AI 库存读取和 OpenAPI 契约验证。 */
@RestController
@RequestMapping("/api/v1/books")
@Validated
public class BookController {
    private final BookService books;
    private final CurrentUser currentUser;
    private final BookCache cache;
    private final BookLimiter limiter;

    /** 注入书目服务、当前用户、详情缓存和限流器，让读写接口共用实际库存。 */
    public BookController(
            BookService books, CurrentUser currentUser, BookCache cache, BookLimiter limiter) {
        this.books = books;
        this.currentUser = currentUser;
        this.cache = cache;
        this.limiter = limiter;
    }

    /** 查询书目时先筛选和排序，再取指定页。未指定 sort 时沿用图书编号顺序。 */
    @GetMapping
    public BookPageResponse list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String isbn,
            @RequestParam(defaultValue = "id") String sort) {
        return books.search(page, size, category, keyword, isbn, sort);
    }

    /** 先申请 book-detail 的 QPS 配额，再查询 Redis 或 MySQL，把命中来源放入响应头。 */
    @GetMapping("/{id}")
    public ResponseEntity<BookResponse> detail(@PathVariable Long id) {
        Entry entry = null;
        try {
            // 所有详情请求先计入同一流控资源，缓存命中也占用配额。
            entry = limiter.enter();
            BookCache.Read read = cache.read(id, () -> books.getById(id));
            return ResponseEntity.ok().header("X-Book-Cache", read.source()).body(read.book());
        } catch (BlockException limited) {
            throw new BookLimiter.Limited();
        } finally {
            if (entry != null) {
                entry.exit();
            }
        }
    }

    /** 校验管理员身份，创建图书并以 201 和 Location 返回新资源。 */
    @PostMapping
    public ResponseEntity<BookResponse> create(@Valid @RequestBody BookUpsertRequest request) {
        BookResponse created = books.create(currentUser.adminId(null), request);
        return ResponseEntity.created(URI.create("/api/v1/books/" + created.getId())).body(created);
    }

    /** 校验管理员身份，按路径 id 更新整本图书资料。 */
    @PutMapping("/{id}")
    public BookResponse update(
            @PathVariable Long id, @Valid @RequestBody BookUpsertRequest request) {
        return books.update(currentUser.adminId(null), id, request);
    }

    /** 使用管理员身份和请求体中的 stockQty 更新指定书目的库存。 */
    @PatchMapping("/{id}/stock")
    public BookResponse stock(
            @PathVariable Long id, @Valid @RequestBody StockUpdateRequest request) {
        return books.updateStock(currentUser.adminId(null), id, request.stockQty());
    }

    /** 删除管理员指定的图书，成功后返回无正文的 204。 */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        books.delete(currentUser.adminId(null), id);
        return ResponseEntity.noContent().build();
    }
}
