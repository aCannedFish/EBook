package com.ebook.backend.semantic;

/** AI 语义搜书返回体，结合 Milvus 余弦相似度与 MySQL 完整图书字段。 */
public record SemanticBookResponse(
        Long bookId,
        String title,
        String author,
        String category,
        Integer price,
        String isbn,
        String coverUrl,
        String description,
        String stockType,
        String stockText,
        Integer stockQty,
        double score) {
}
