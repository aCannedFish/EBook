package com.ebook.backend.service;

import com.ebook.backend.dto.BookResponse;
import com.ebook.backend.dto.BookPageResponse;
import com.ebook.backend.dto.BookUpsertRequest;
import com.ebook.backend.entity.Book;
import java.util.List;

/**
 * 图书业务服务接口。
 */
public interface BookService {

    List<BookResponse> listAll();

    /** 原有调用按图书编号分页。 */
    default BookPageResponse search(int page, int size, String category, String keyword, String isbn) {
        return search(page, size, category, keyword, isbn, "id");
    }

    BookPageResponse search(int page, int size, String category, String keyword, String isbn, String sort);

    BookResponse updateStock(Long operatorId, Long id, int stockQty);

    BookResponse getById(Long id);

    Book findEntityById(Long id);

    BookResponse create(Long operatorId, BookUpsertRequest request);

    BookResponse update(Long operatorId, Long id, BookUpsertRequest request);

    void delete(Long operatorId, Long id);
}
