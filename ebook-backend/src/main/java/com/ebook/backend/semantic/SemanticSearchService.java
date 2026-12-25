package com.ebook.backend.semantic;

import com.ebook.backend.entity.Book;
import com.ebook.backend.repository.BookRepository;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 将自然语言查询实时向量化并在 Milvus 中执行 Top-K 语义召回与标量过滤，再补全书城详情。 */
@Service
public class SemanticSearchService {

    private final EmbeddingClient embeddingClient;
    private final MilvusVectorClient milvusVectorClient;
    private final BookRepository bookRepository;

    public SemanticSearchService(
            EmbeddingClient embeddingClient,
            MilvusVectorClient milvusVectorClient,
            BookRepository bookRepository) {
        this.embeddingClient = embeddingClient;
        this.milvusVectorClient = milvusVectorClient;
        this.bookRepository = bookRepository;
    }

    public List<SemanticBookResponse> search(String query, String category, Integer maxPrice, int topK) {
        List<Double> vector = embeddingClient.embed(query.trim());
        List<MilvusVectorClient.VectorHit> hits = milvusVectorClient.search(vector, topK, category, maxPrice);
        if (hits.isEmpty()) {
            return List.of();
        }
        List<Long> bookIds = hits.stream()
                .map(MilvusVectorClient.VectorHit::bookId)
                .toList();
        Map<Long, Book> booksById = bookRepository.findAllById(bookIds).stream()
                .collect(Collectors.toMap(Book::getId, Function.identity()));
        return hits.stream()
                .map(hit -> toResponse(hit, booksById.get(hit.bookId())))
                .toList();
    }

    private SemanticBookResponse toResponse(MilvusVectorClient.VectorHit hit, Book book) {
        if (book == null) {
            return new SemanticBookResponse(
                    hit.bookId(),
                    hit.title(),
                    "",
                    hit.category(),
                    hit.price(),
                    "",
                    "/assets/logo.svg",
                    "",
                    "ok",
                    "有货",
                    0,
                    hit.score());
        }
        return new SemanticBookResponse(
                book.getId(),
                book.getTitle(),
                book.getAuthor(),
                book.getCategory(),
                book.getPrice(),
                book.getIsbn(),
                book.getCoverUrl(),
                book.getDescription(),
                book.getStockType(),
                book.getStockText(),
                book.getStockQty(),
                hit.score());
    }
}
