package com.ebook.backend.recommend;

import com.ebook.backend.entity.Book;
import com.ebook.backend.repository.BookRepository;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 结合 Neo4j 1~2 度好友购书图谱与 MySQL 书目信息生成个性化推荐列表。 */
@Service
public class RecommendService {

    private final UserGraphRepository userGraphRepository;
    private final BookRepository bookRepository;

    public RecommendService(UserGraphRepository userGraphRepository, BookRepository bookRepository) {
        this.userGraphRepository = userGraphRepository;
        this.bookRepository = bookRepository;
    }

    /** 查询指定用户的 1~2 度好友已购但本人未购的图书，并按图谱排序补充书城元数据。 */
    public List<RecommendedBookResponse> recommendForUser(String username, int limit) {
        List<BookRecommendationProjection> projections =
                userGraphRepository.findFriendRecommendations(username, limit);
        if (projections.isEmpty()) {
            return List.of();
        }
        List<Long> bookIds = projections.stream()
                .map(BookRecommendationProjection::bookId)
                .toList();
        Map<Long, Book> booksById = bookRepository.findAllById(bookIds).stream()
                .collect(Collectors.toMap(Book::getId, Function.identity()));
        return projections.stream()
                .map(item -> toResponse(item, booksById.get(item.bookId())))
                .toList();
    }

    private RecommendedBookResponse toResponse(BookRecommendationProjection projection, Book book) {
        if (book == null) {
            return new RecommendedBookResponse(
                    projection.bookId(),
                    projection.title(),
                    "",
                    "",
                    0,
                    "",
                    "/assets/logo.svg",
                    "ok",
                    "有货",
                    0,
                    projection.friendPurchaseCount(),
                    projection.friendUsernames(),
                    projection.minDegree());
        }
        return new RecommendedBookResponse(
                book.getId(),
                book.getTitle(),
                book.getAuthor(),
                book.getCategory(),
                book.getPrice(),
                book.getIsbn(),
                book.getCoverUrl(),
                book.getStockType(),
                book.getStockText(),
                book.getStockQty(),
                projection.friendPurchaseCount(),
                projection.friendUsernames(),
                projection.minDegree());
    }
}
