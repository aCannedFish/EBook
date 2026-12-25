package com.ebook.backend.recommend;

import org.springframework.data.neo4j.repository.Neo4jRepository;

/** 图书图谱节点仓储，配合 UserGraphRepository 管理图谱实体。 */
public interface BookGraphRepository extends Neo4jRepository<BookNode, Long> {
}
