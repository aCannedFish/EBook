package com.ebook.backend.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 调用 Milvus RESTful API v2 执行 HNSW 近似最近邻（COSINE）检索与标量元数据过滤。 */
@Component
public class MilvusVectorClient {

    public record VectorHit(long bookId, String title, String category, int price, double score) {
    }

    private final SemanticProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public MilvusVectorClient(SemanticProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
                .proxy(ProxySelector.of(null))
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** 在 book_vectors 集合中执行 Top-K 语义检索，支持按分类与最高价格标量过滤。 */
    public List<VectorHit> search(List<Double> vector, int topK, String category, Integer maxPrice) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("collectionName", properties.getCollection());
        payload.put("annsField", "embedding");
        payload.put("data", List.of(vector));
        payload.put("limit", topK);
        payload.put("outputFields", List.of("book_id", "title", "category", "price"));
        payload.put("searchParams", Map.of("metricType", "COSINE", "params", Map.of("ef", 64)));
        payload.put("consistencyLevel", "Eventually");
        String filter = buildFilter(category, maxPrice);
        if (!filter.isEmpty()) {
            payload.put("filter", filter);
        }

        String endpoint = properties.getMilvusUrl().replaceAll("/+$", "") + "/v2/vectordb/entities/search";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException(
                        "Milvus 检索返回 HTTP " + response.statusCode() + ": " + response.body());
            }
            JsonNode root = mapper.readTree(response.body());
            if (root.path("code").asInt(-1) != 0) {
                throw new IllegalStateException("Milvus 检索失败: " + root.path("message").asText());
            }
            List<VectorHit> hits = new ArrayList<>();
            for (JsonNode node : root.path("data")) {
                long bookId = node.path("book_id").asLong(node.path("id").asLong(0));
                if (bookId <= 0) {
                    continue;
                }
                double rawScore = node.path("distance").asDouble(0.0);
                double rounded = Math.round(rawScore * 10000.0) / 10000.0;
                hits.add(new VectorHit(
                        bookId,
                        node.path("title").asText(""),
                        node.path("category").asText(""),
                        node.path("price").asInt(0),
                        rounded));
            }
            return hits;
        } catch (IOException | InterruptedException error) {
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("连接 Milvus 向量数据库失败，请确认 Milvus 已启动", error);
        }
    }

    static String buildFilter(String category, Integer maxPrice) {
        List<String> clauses = new ArrayList<>();
        if (category != null && !category.isBlank()) {
            String escaped = category.trim().replace("\\", "\\\\").replace("\"", "\\\"");
            clauses.add("category == \"" + escaped + "\"");
        }
        if (maxPrice != null) {
            clauses.add("price <= " + maxPrice);
        }
        return String.join(" and ", clauses);
    }
}
