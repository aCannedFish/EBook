package com.ebook.backend.recommend;

import java.util.List;

/** 好友在读推荐接口返回体，合并 Neo4j 图谱聚合热度与 MySQL 图书详情。 */
public record RecommendedBookResponse(
        Long bookId,
        String title,
        String author,
        String category,
        Integer price,
        String isbn,
        String coverUrl,
        String stockType,
        String stockText,
        Integer stockQty,
        long friendPurchaseCount,
        List<String> friendUsernames,
        int minDegree) {
}
