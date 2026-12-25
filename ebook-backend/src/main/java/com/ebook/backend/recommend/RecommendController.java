package com.ebook.backend.recommend;

import com.ebook.backend.security.BookstorePrincipal;
import com.ebook.backend.security.CurrentUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 基于 Neo4j 社交图谱提供“好友在读 / 猜你喜欢”图书推荐接口。 */
@RestController
@Validated
@RequestMapping("/api/recommend")
public class RecommendController {

    private final RecommendService recommendService;
    private final CurrentUser currentUser;

    public RecommendController(RecommendService recommendService, CurrentUser currentUser) {
        this.recommendService = recommendService;
        this.currentUser = currentUser;
    }

    /** 返回当前登录用户（或管理员指定的目标用户）1~2 度好友购买过且本人未购买的推荐书单。 */
    @GetMapping("/books")
    public List<RecommendedBookResponse> recommendBooks(
            @RequestParam(required = false) String username,
            @RequestParam(defaultValue = "8") @Min(1) @Max(20) int limit) {
        BookstorePrincipal principal = currentUser.principal();
        String targetUsername = (username == null || username.isBlank())
                ? principal.username()
                : username.trim();
        if (!principal.admin() && !principal.username().equals(targetUsername)) {
            throw new AccessDeniedException("不能查询其他用户的推荐列表");
        }
        return recommendService.recommendForUser(targetUsername, limit);
    }
}
