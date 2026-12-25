package com.ebook.backend.review;

import com.ebook.backend.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 为书籍详情页提供 MongoDB 评价、回复与汇总结果。 */
@RestController
@Profile("!test")
@ConditionalOnProperty(name = "app.reviews.enabled", havingValue = "true", matchIfMissing = true)
@RequestMapping("/api/v1/books/{bookId}/reviews")
public class ReviewController {
    private final ReviewService reviews;
    private final CurrentUser user;

    /** 复用书城的登录身份填写评论人和回复人。 */
    public ReviewController(ReviewService reviews, CurrentUser user) {
        this.reviews = reviews;
        this.user = user;
    }

    public record NewReview(@Min(1) @Max(5) int rating, @NotBlank @Size(max = 2000) String text) {}
    public record NewReply(@NotBlank @Size(max = 2000) String text) {}

    /** 查看当前书籍的评价，回复随父评价一起返回。 */
    @GetMapping
    public List<Review> list(@PathVariable long bookId) {
        return reviews.list(bookId);
    }

    /** 在数据库中执行聚合，空书评返回零条评论、零条回复和空平均分。 */
    @GetMapping("/statistics")
    public Document statistics(@PathVariable long bookId) throws IOException {
        return reviews.statistics(bookId);
    }

    /** 新评价使用登录用户名，并限制评分为 1 至 5。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Review add(@PathVariable long bookId, @Valid @RequestBody NewReview body) {
        return reviews.add(bookId, user.principal().username(), body.rating(), body.text());
    }

    /** 将回复追加到 URL 指定的评价，成功后前端重新读取评论和统计。 */
    @PostMapping("/{id}/replies")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reply(@PathVariable long bookId, @PathVariable String id, @Valid @RequestBody NewReply body) {
        reviews.reply(bookId, id, user.principal().username(), body.text());
    }
}
