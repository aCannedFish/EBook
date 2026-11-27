package com.ebook.backend.service.impl;

import com.ebook.backend.dto.BookPageResponse;
import com.ebook.backend.dto.BookResponse;
import com.ebook.backend.dto.BookUpsertRequest;
import com.ebook.backend.entity.Book;
import com.ebook.backend.exception.ResourceNotFoundException;
import com.ebook.backend.repository.BookRepository;
import com.ebook.backend.repository.UserRepository;
import com.ebook.backend.service.BookService;
import com.ebook.backend.service.support.AdminGuard;
import com.ebook.backend.service.support.StockHelper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/** {@link BookService} 的 Spring 实现。 */
@Service
public class BookServiceImpl implements BookService {

    private final BookRepository bookRepository;
    private final UserRepository userRepository;
    private final com.ebook.backend.architecture.BookCache cache;

    @Value("${app.books.query-delay-ms:0}")
    private long queryDelayMillis;

    /** 注入图书和用户仓库以及详情缓存，供管理员写库与缓存失效使用。 */
    public BookServiceImpl(
            BookRepository bookRepository,
            UserRepository userRepository,
            com.ebook.backend.architecture.BookCache cache) {
        this.bookRepository = bookRepository;
        this.userRepository = userRepository;
        this.cache = cache;
    }

    /** 读取所有图书并转换为与详情接口一致的 DTO。 */
    @Override
    public List<BookResponse> listAll() {
        return bookRepository.findAll().stream().map(this::toResponse).toList();
    }

    /** 将分页和过滤交给数据库，前端、库存 Skill 与导购共用同一数据源。 */
    @Override
    public BookPageResponse search(
            int page, int size, String category, String keyword, String isbn, String sort) {
        simulateSlowQuery();
        Specification<Book> filters = (book, query, cb) -> cb.conjunction();
        if (category != null && !category.isBlank()) {
            filters = filters.and((book, query, cb) -> cb.equal(book.get("category"), category));
        }
        if (keyword != null && !keyword.isBlank()) {
            String pattern = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
            filters =
                    filters.and(
                            (book, query, cb) ->
                                    cb.or(
                                            cb.like(cb.lower(book.get("title")), pattern),
                                            cb.like(cb.lower(book.get("author")), pattern),
                                            cb.like(cb.lower(book.get("category")), pattern)));
        }
        if (isbn != null && !isbn.isBlank()) {
            String normalized = isbn.replace("-", "").replace(" ", "");
            filters =
                    filters.and(
                            (book, query, cb) ->
                                    cb.equal(
                                            cb.function(
                                                    "replace",
                                                    String.class,
                                                    book.get("isbn"),
                                                    cb.literal("-"),
                                                    cb.literal("")),
                                            normalized));
        }
        // 分类排序时，同类书从低价排到高价。同价时按唯一编号排序，保证各页顺序一致。
        Sort ordering = switch (sort) {
            case "id" -> Sort.by("id");
            case "price-asc" -> Sort.by("price", "id");
            case "price-desc" -> Sort.by(Sort.Order.desc("price"), Sort.Order.asc("id"));
            case "category-price" -> Sort.by("category", "price", "id");
            default -> throw new IllegalArgumentException("不支持的图书排序方式");
        };
        var results = bookRepository.findAll(filters, PageRequest.of(page, size, ordering));
        return new BookPageResponse(
                results.getContent().stream().map(this::toResponse).toList(),
                page,
                size,
                results.getTotalElements(),
                results.getTotalPages());
    }

    /** 在真实书城库存记录上执行部分更新，随后库存查询工具立即读取到新值。 */
    @Override
    @Transactional
    public BookResponse updateStock(Long operatorId, Long id, int stockQty) {
        AdminGuard.ensureAdmin(userRepository, operatorId);
        Book book = findEntityById(id);
        book.setStockQty(stockQty);
        cache.invalidate(id);
        StockHelper.syncStockDisplay(book);
        return toResponse(bookRepository.save(book));
    }

    /** 仅模拟可配置的数据库等待，不持有 synchronized 锁阻塞虚拟线程载体。 */
    private void simulateSlowQuery() {
        if (queryDelayMillis <= 0) {
            return;
        }
        try {
            Thread.sleep(queryDelayMillis);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("查询被中断", error);
        }
    }

    /** 按配置模拟查询延时，并把实际图书行转换为详情 DTO，作为缓存回源函数。 */
    @Override
    public BookResponse getById(Long id) {
        simulateSlowQuery();
        return toResponse(findEntityById(id));
    }

    /** 按主键读取图书，缺失时抛出资源异常，供详情缓存记录空值。 */
    @Override
    public Book findEntityById(Long id) {
        return bookRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("book not found: " + id));
    }

    /** 检查管理员身份和 ISBN 唯一性，保存新书后清理该主键可能存在的空值缓存。 */
    @Override
    public BookResponse create(Long operatorId, BookUpsertRequest request) {
        AdminGuard.ensureAdmin(userRepository, operatorId);
        bookRepository
                .findByIsbn(request.getIsbn())
                .ifPresent(
                        book -> {
                            throw new IllegalArgumentException("isbn already exists");
                        });
        Book book = new Book();
        applyUpsert(book, request);
        Book saved = bookRepository.save(book);
        cache.invalidate(saved.getId());
        return toResponse(saved);
    }

    /** 校验 ISBN 是否属于其他图书，保存修改后清理对应的详情缓存。 */
    @Override
    public BookResponse update(Long operatorId, Long id, BookUpsertRequest request) {
        AdminGuard.ensureAdmin(userRepository, operatorId);
        Book book = findEntityById(id);
        bookRepository
                .findByIsbn(request.getIsbn())
                .ifPresent(
                        existing -> {
                            if (!existing.getId().equals(id)) {
                                throw new IllegalArgumentException("isbn already exists");
                            }
                        });
        applyUpsert(book, request);
        Book saved = bookRepository.save(book);
        cache.invalidate(id);
        return toResponse(saved);
    }

    /** 检查管理员身份并删除实体，随后清理同一书号的缓存。 */
    @Override
    public void delete(Long operatorId, Long id) {
        AdminGuard.ensureAdmin(userRepository, operatorId);
        Book book = findEntityById(id);
        bookRepository.delete(book);
        cache.invalidate(id);
    }

    /** 将管理表单的书目字段写入实体，并按库存数量生成展示标签。 */
    private void applyUpsert(Book book, BookUpsertRequest request) {
        book.setTitle(request.getTitle());
        book.setAuthor(request.getAuthor());
        book.setPrice(request.getPrice());
        book.setCategory(request.getCategory());
        book.setPublisher(request.getPublisher());
        book.setIsbn(request.getIsbn());
        book.setFormat(request.getFormat());
        book.setStockQty(request.getStockQty());
        book.setCoverUrl(request.getCoverUrl());
        book.setDescription(request.getDescription());
        StockHelper.syncStockDisplay(book);
    }

    /** 将书目实体转换为详情响应，这些字段也是 Redis 中保存的书目内容。 */
    private BookResponse toResponse(Book book) {
        BookResponse response = new BookResponse();
        response.setId(book.getId());
        response.setTitle(book.getTitle());
        response.setAuthor(book.getAuthor());
        response.setPrice(book.getPrice());
        response.setCategory(book.getCategory());
        response.setPublisher(book.getPublisher());
        response.setIsbn(book.getIsbn());
        response.setFormat(book.getFormat());
        response.setStockType(book.getStockType());
        response.setStockText(book.getStockText());
        response.setStockQty(book.getStockQty());
        response.setCoverUrl(book.getCoverUrl());
        response.setDescription(book.getDescription());
        return response;
    }
}
