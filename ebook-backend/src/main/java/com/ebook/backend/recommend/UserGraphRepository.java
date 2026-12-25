package com.ebook.backend.recommend;

import java.util.List;
import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;
import org.springframework.data.repository.query.Param;

/** 用户图谱仓储：利用 Neo4j 多跳遍历实现 1~2 度好友购书推荐。 */
public interface UserGraphRepository extends Neo4jRepository<UserNode, String> {

    /**
     * 沿着 FRIEND_OF 关系做 1~2 度无向遍历，找出好友买过但当前用户未购买的图书，
     * 使用 DISTINCT 去重好友并按好友购买人数降序返回。
     */
    @Query("""
            MATCH p = (u:User {username: $username})-[:FRIEND_OF*1..2]-(friend:User)-[:PURCHASED]->(b:Book)
            WHERE friend <> u AND NOT (u)-[:PURCHASED]->(b)
            RETURN b.bookId AS bookId,
                   b.title AS title,
                   count(DISTINCT friend) AS friendPurchaseCount,
                   collect(DISTINCT friend.username) AS friendUsernames,
                   min(length(p) - 1) AS minDegree
            ORDER BY friendPurchaseCount DESC, minDegree ASC, b.bookId ASC
            LIMIT $limit
            """)
    List<BookRecommendationProjection> findFriendRecommendations(
            @Param("username") String username,
            @Param("limit") int limit);
}
