// Neo4j 图谱初始化脚本：定义唯一性约束并使用 MERGE 录入无重复测试数据

// 1. 唯一性约束：确保 User.username 与 Book.bookId 全局唯一
CREATE CONSTRAINT user_username_unique IF NOT EXISTS
FOR (u:User) REQUIRE u.username IS UNIQUE;

CREATE CONSTRAINT book_bookId_unique IF NOT EXISTS
FOR (b:Book) REQUIRE b.bookId IS UNIQUE;

// 2. 初始化用户节点（包含书城当前用户 DefaultUser、admin 及社交好友）
MERGE (uDefault:User {username: 'DefaultUser'})
  ON CREATE SET uDefault.displayName = '默认顾客'
MERGE (uAdmin:User {username: 'admin'})
  ON CREATE SET uAdmin.displayName = '系统管理员'
MERGE (uAlice:User {username: 'alice'})
  ON CREATE SET uAlice.displayName = '林晓雪'
MERGE (uBob:User {username: 'bob'})
  ON CREATE SET uBob.displayName = '陈志远'
MERGE (uCarol:User {username: 'carol'})
  ON CREATE SET uCarol.displayName = '周思敏'
MERGE (uDave:User {username: 'dave'})
  ON CREATE SET uDave.displayName = '吴宇航'
MERGE (uEve:User {username: 'eve'})
  ON CREATE SET uEve.displayName = '徐子涵'

// 3. 初始化图书节点（bookId 与 title 对应书城 MySQL books 表）
MERGE (b1:Book {bookId: 1})
  SET b1.title = 'Digital Fundamentals'
MERGE (b2:Book {bookId: 2})
  SET b2.title = 'Fundamentals of Computer Graphics'
MERGE (b4:Book {bookId: 4})
  SET b4.title = 'Introduction To Algorithms'
MERGE (b9:Book {bookId: 9})
  SET b9.title = '微服务架构设计模式'
MERGE (b10:Book {bookId: 10})
  SET b10.title = '微服务设计'
MERGE (b13:Book {bookId: 13})
  SET b13.title = 'Structure and Interpretation of Computer Programs'
MERGE (b17:Book {bookId: 17})
  SET b17.title = 'Refactoring: Improving the Design of Existing Code'
MERGE (b18:Book {bookId: 18})
  SET b18.title = 'Design Patterns: Elements of Reusable Object-Oriented Software'
MERGE (b21:Book {bookId: 21})
  SET b21.title = 'Modern Operating Systems'
MERGE (b35:Book {bookId: 35})
  SET b35.title = 'Designing Data-Intensive Applications'
MERGE (b36:Book {bookId: 36})
  SET b36.title = 'Deep Learning'
MERGE (b53:Book {bookId: 53})
  SET b53.title = '深入理解计算机系统（原书第3版）'

// 4. 构建好友关系（1度、2度与3度对照网络）
// DefaultUser 的 1 度好友：alice, bob
MERGE (uDefault)-[:FRIEND_OF]->(uAlice)
MERGE (uDefault)-[:FRIEND_OF]->(uBob)
// alice 的好友：carol, admin（相对于 DefaultUser 为 2 度好友）
MERGE (uAlice)-[:FRIEND_OF]->(uCarol)
MERGE (uAlice)-[:FRIEND_OF]->(uAdmin)
// bob 的好友：carol, dave（相对于 DefaultUser 为 2 度好友）
MERGE (uBob)-[:FRIEND_OF]->(uCarol)
MERGE (uBob)-[:FRIEND_OF]->(uDave)
// dave 的好友：eve（相对于 DefaultUser 为 3 度好友，用于验证 *1..2 跳数边界）
MERGE (uDave)-[:FRIEND_OF]->(uEve)

// 5. 构建购书关系（PURCHASED）
// DefaultUser 已购图书（查询推荐时通过 WHERE NOT 过滤）
MERGE (uDefault)-[:PURCHASED]->(b1)
MERGE (uDefault)-[:PURCHASED]->(b2)
MERGE (uDefault)-[:PURCHASED]->(b4)

// admin 已购图书
MERGE (uAdmin)-[:PURCHASED]->(b1)
MERGE (uAdmin)-[:PURCHASED]->(b53)

// 1 度好友购书记录
MERGE (uAlice)-[:PURCHASED]->(b1)
MERGE (uAlice)-[:PURCHASED]->(b35)
MERGE (uAlice)-[:PURCHASED]->(b18)
MERGE (uAlice)-[:PURCHASED]->(b9)

MERGE (uBob)-[:PURCHASED]->(b4)
MERGE (uBob)-[:PURCHASED]->(b35)
MERGE (uBob)-[:PURCHASED]->(b17)
MERGE (uBob)-[:PURCHASED]->(b10)

// 2 度好友购书记录
MERGE (uCarol)-[:PURCHASED]->(b35)
MERGE (uCarol)-[:PURCHASED]->(b18)
MERGE (uCarol)-[:PURCHASED]->(b13)

MERGE (uDave)-[:PURCHASED]->(b35)
MERGE (uDave)-[:PURCHASED]->(b17)
MERGE (uDave)-[:PURCHASED]->(b21)

// 3 度好友 eve 独有购书记录（不应出现在 DefaultUser 的 1~2 度推荐中）
MERGE (uEve)-[:PURCHASED]->(b36);
