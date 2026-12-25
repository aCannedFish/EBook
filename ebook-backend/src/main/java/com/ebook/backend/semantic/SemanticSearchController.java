package com.ebook.backend.semantic;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 基于 Milvus 向量数据库暴露“AI 语义搜书 / 灵感找书”检索接口。 */
@RestController
@Validated
@RequestMapping("/api/books")
public class SemanticSearchController {

    private final SemanticSearchService semanticSearchService;

    public SemanticSearchController(SemanticSearchService semanticSearchService) {
        this.semanticSearchService = semanticSearchService;
    }

    /** 接收自然语言描述与可选标量过滤条件（分类、最高价格），返回 Top-K 语义匹配图书及相似度得分。 */
    @GetMapping("/semantic-search")
    public List<SemanticBookResponse> semanticSearch(
            @RequestParam @NotBlank(message = "检索描述不能为空") @Size(max = 500) String query,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) @Min(0) Integer maxPrice,
            @RequestParam(defaultValue = "8") @Min(1) @Max(20) int topK) {
        return semanticSearchService.search(query, category, maxPrice, topK);
    }
}
