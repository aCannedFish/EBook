package com.ebook.backend.recommend;

import java.util.List;

/** Neo4j 自定义 Cypher 聚合查询的结果投影。 */
public record BookRecommendationProjection(
        Long bookId,
        String title,
        long friendPurchaseCount,
        List<String> friendUsernames,
        int minDegree) {
}
