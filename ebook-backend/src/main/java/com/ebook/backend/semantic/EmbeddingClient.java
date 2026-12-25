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
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 调用 OpenAI 兼容 /v1/embeddings 接口，将自然语言查询实时转换为稠密向量。 */
@Component
public class EmbeddingClient {

    private final SemanticProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public EmbeddingClient(SemanticProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        // 显式禁用代理，确保本机 127.0.0.1 调用不受系统 HTTP_PROXY 环境变量影响。
        this.http = HttpClient.newBuilder()
                .proxy(ProxySelector.of(null))
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** 将单条自然语言查询编码为浮点向量。 */
    public List<Double> embed(String text) {
        try {
            String body = mapper.writeValueAsString(Map.of(
                    "model", properties.getEmbeddingModel(),
                    "input", List.of(text)));
            var builder = HttpRequest.newBuilder(URI.create(properties.getEmbeddingUrl()))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json");
            if (properties.getEmbeddingApiKey() != null && !properties.getEmbeddingApiKey().isBlank()) {
                builder.header("Authorization", "Bearer " + properties.getEmbeddingApiKey().trim());
            }
            HttpResponse<String> response = http.send(
                    builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException(
                        "Embedding 服务返回错误状态 " + response.statusCode() + ": " + response.body());
            }
            JsonNode root = mapper.readTree(response.body());
            JsonNode vectorNode = root.path("data").path(0).path("embedding");
            if (!vectorNode.isArray() || vectorNode.isEmpty()) {
                throw new IllegalStateException("Embedding 响应缺少有效向量数组");
            }
            List<Double> vector = new ArrayList<>(vectorNode.size());
            for (JsonNode element : vectorNode) {
                vector.add(element.asDouble());
            }
            return vector;
        } catch (IOException | InterruptedException error) {
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("调用 Embedding 服务失败，请确认 Agent 服务已启动", error);
        }
    }
}
