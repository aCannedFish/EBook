package com.ebook.backend.recommend;

import java.util.Objects;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;

/** 图书图谱节点，使用书城 MySQL 中的图书主键作为图节点业务标识。 */
@Node("Book")
public class BookNode {

    @Id
    private Long bookId;

    private String title;

    public BookNode() {
    }

    public BookNode(Long bookId, String title) {
        this.bookId = bookId;
        this.title = title;
    }

    public Long getBookId() {
        return bookId;
    }

    public void setBookId(Long bookId) {
        this.bookId = bookId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BookNode bookNode)) {
            return false;
        }
        return Objects.equals(bookId, bookNode.bookId);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(bookId);
    }
}
