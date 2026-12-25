package com.ebook.backend.review;

import com.ebook.backend.exception.ResourceNotFoundException;
import com.ebook.backend.repository.BookRepository;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.UpdateOptions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.bson.Document;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

@Service
@Profile("!test")
@ConditionalOnProperty(name = "app.reviews.enabled", havingValue = "true", matchIfMissing = true)
public class ReviewService implements ApplicationRunner {
    private final MongoTemplate mongo;
    private final BookRepository books;

    /** 图书身份取自书城 MySQL，评论正文与统计由 MongoDB 提供。 */
    public ReviewService(MongoTemplate mongo, BookRepository books) {
        this.mongo = mongo;
        this.books = books;
    }

    /** 根据 ISBN 绑定本机实际书号，只在样例首次出现时插入，保留用户后续追加的回复。 */
    @Override
    public void run(ApplicationArguments args) throws IOException {
        var collection = mongo.getCollection("reviews");
        collection.createIndex(Indexes.ascending("bookId"));
        for (Document sample : readArray("samples.json")) {
            String isbn = (String) sample.remove("isbn");
            String key = (String) sample.remove("sample");
            books.findByIsbn(isbn).ifPresent(book -> {
                sample.put("bookId", book.getId());
                String id = "sample-" + book.getId() + "-" + key;
                collection.updateOne(new Document("_id", id), new Document("$setOnInsert", sample),
                        new UpdateOptions().upsert(true));
            });
        }
    }

    /** 文件保持为标准 JSON 数组，可用同一文件在 mongosh 中复现管道。 */
    private List<Document> readArray(String filename) throws IOException {
        var resource = new ClassPathResource("reviews/" + filename);
        String json = resource.getContentAsString(StandardCharsets.UTF_8);
        return Document.parse("{\"items\":" + json + "}").getList("items", Document.class);
    }

    /** 校验 URL 的图书编号，避免向不存在的图书添加评价。 */
    private void requireBook(long bookId) {
        if (!books.existsById(bookId)) {
            throw new ResourceNotFoundException("图书不存在");
        }
    }

    /** 先用书号筛选，再分别计算评论平均分和回复数，避免回复多的评论重复计分。 */
    public Document statistics(long bookId) throws IOException {
        requireBook(bookId);
        var pipeline = readArray("statistics.json");
        pipeline.getFirst().get("$match", Document.class).put("bookId", bookId);
        return mongo.getCollection("reviews").aggregate(pipeline).first();
    }

    /** 返回指定图书的评论及其嵌套回复。 */
    public List<Review> list(long bookId) {
        requireBook(bookId);
        var query = Query.query(Criteria.where("bookId").is(bookId)).with(Sort.by("_id"));
        return mongo.find(query, Review.class);
    }

    /** 作者来自已登录的书城账号，新增评价时回复列表为空。 */
    public Review add(long bookId, String author, int rating, String text) {
        requireBook(bookId);
        return mongo.insert(new Review(UUID.randomUUID().toString(), bookId, author, rating,
                text.strip(), List.of()));
    }

    /** 同时匹配书号与评价编号，使用一次原子追加，保留其他用户同时提交的回复。 */
    public void reply(long bookId, String id, String author, String text) {
        requireBook(bookId);
        var query = Query.query(Criteria.where("_id").is(id).and("bookId").is(bookId));
        var result = mongo.updateFirst(query, new Update().push("replies", new Review.Reply(author, text.strip())),
                Review.class);
        if (result.getMatchedCount() == 0) {
            throw new ResourceNotFoundException("该书下没有这条评价");
        }
    }
}
