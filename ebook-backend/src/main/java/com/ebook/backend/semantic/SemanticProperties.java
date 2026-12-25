package com.ebook.backend.semantic;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** AI 语义搜书所需的 Milvus 与 Embedding 服务连接配置。 */
@Component
@ConfigurationProperties(prefix = "app.semantic")
public class SemanticProperties {

    private String milvusUrl = "http://127.0.0.1:19530";
    private String collection = "book_vectors";
    private String embeddingUrl = "http://127.0.0.1:8000/v1/embeddings";
    private String embeddingModel = "BAAI/bge-small-zh-v1.5";
    private String embeddingApiKey = "";

    public String getMilvusUrl() {
        return milvusUrl;
    }

    public void setMilvusUrl(String milvusUrl) {
        this.milvusUrl = milvusUrl;
    }

    public String getCollection() {
        return collection;
    }

    public void setCollection(String collection) {
        this.collection = collection;
    }

    public String getEmbeddingUrl() {
        return embeddingUrl;
    }

    public void setEmbeddingUrl(String embeddingUrl) {
        this.embeddingUrl = embeddingUrl;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public String getEmbeddingApiKey() {
        return embeddingApiKey;
    }

    public void setEmbeddingApiKey(String embeddingApiKey) {
        this.embeddingApiKey = embeddingApiKey;
    }
}
