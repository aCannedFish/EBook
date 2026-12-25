package com.ebook.backend.recommend;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Relationship;

/** 用户图谱节点，建模社交好友（FRIEND_OF）与购书记录（PURCHASED）关系。 */
@Node("User")
public class UserNode {

    @Id
    private String username;

    private String displayName;

    @Relationship(type = "FRIEND_OF", direction = Relationship.Direction.OUTGOING)
    private Set<UserNode> friends = new HashSet<>();

    @Relationship(type = "PURCHASED", direction = Relationship.Direction.OUTGOING)
    private Set<BookNode> purchasedBooks = new HashSet<>();

    public UserNode() {
    }

    public UserNode(String username, String displayName) {
        this.username = username;
        this.displayName = displayName;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public Set<UserNode> getFriends() {
        return friends;
    }

    public void setFriends(Set<UserNode> friends) {
        this.friends = friends;
    }

    public Set<BookNode> getPurchasedBooks() {
        return purchasedBooks;
    }

    public void setPurchasedBooks(Set<BookNode> purchasedBooks) {
        this.purchasedBooks = purchasedBooks;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof UserNode userNode)) {
            return false;
        }
        return Objects.equals(username, userNode.username);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(username);
    }
}
