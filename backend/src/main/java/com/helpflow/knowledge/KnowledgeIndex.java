package com.helpflow.knowledge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.ai.ModelProvider;
import com.helpflow.common.Hashes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.helpflow.knowledge.KnowledgeRecords.*;

@Component
class KnowledgeIndex {
    private static final int CANDIDATES = 30;
    private final RestClient elastic;
    private final ObjectMapper json;
    private final String profile;
    private final String index;
    private boolean initialized;

    KnowledgeIndex(@Value("${helpflow.knowledge.elasticsearch-url}") String url, ModelProvider models, ObjectMapper json) {
        this.json = json;
        profile = Hashes.sha256(models.embeddingProfile());
        index = "helpflow-knowledge-" + profile.substring(0, 16);
        var http = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        http.setReadTimeout(Duration.ofSeconds(15));
        elastic = RestClient.builder().baseUrl(url).requestFactory(http).build();
    }

    String profile() {
        return profile;
    }

    void write(Job job, List<Chunk> chunks, List<float[]> vectors) throws JsonProcessingException {
        ensureIndex();
        var payload = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            Chunk chunk = chunks.get(i);
            String id = job.id() + ":" + job.processingToken() + ":" + chunk.ordinal();
            payload.append(json.writeValueAsString(Map.of("index", Map.of("_id", id)))).append('\n');
            payload.append(json.writeValueAsString(Map.of(
                    "tenantId", job.tenantId(), "documentId", job.documentId(), "versionId", job.id(),
                    "revision", job.revision(), "name", job.name(), "generation", job.processingToken(),
                    "location", chunk.location(), "text", chunk.text(), "vector", vectors.get(i)))).append('\n');
        }
        JsonNode result = elastic.post().uri("/{index}/_bulk?refresh=wait_for", index)
                .contentType(MediaType.parseMediaType("application/x-ndjson"))
                .body(payload.toString().getBytes(StandardCharsets.UTF_8))
                .retrieve().body(JsonNode.class);
        if (result.required("errors").asBoolean()) {
            String type = result.required("items").findValues("error").getFirst().path("type").asText();
            throw new IllegalStateException("Elasticsearch 批量索引失败 [" + type + "]");
        }
    }

    List<List<Source>> retrieve(long tenantId, List<String> generations, String query, float[] vector) {
        var filters = List.of(Map.of("term", Map.of("tenantId", tenantId)),
                Map.of("terms", Map.of("generation", generations)));
        var bm25 = Map.of(
                "bool", Map.of("filter", filters, "must", List.of(Map.of("match", Map.of(
                        "text", Map.of("query", query, "minimum_should_match", "55%"))))));
        var knn = Map.of("field", "vector", "query_vector", vector, "k", CANDIDATES, "num_candidates", 100,
                "similarity", 0.30, "filter", filters);
        return List.of(search(Map.of("query", bm25)), search(Map.of("knn", knn)));
    }

    private List<Source> search(Map<String, Object> lane) {
        var query = new java.util.LinkedHashMap<>(lane);
        query.put("size", CANDIDATES);
        query.put("_source", List.of("documentId", "versionId", "revision", "name", "location", "text"));
        JsonNode result = elastic.post().uri("/{index}/_search", index).contentType(MediaType.APPLICATION_JSON)
                .body(query).retrieve().body(JsonNode.class);
        var sources = new ArrayList<Source>();
        for (JsonNode hit : result.required("hits").required("hits")) {
            JsonNode source = hit.required("_source");
            sources.add(new Source(hit.required("_id").asText(), source.required("documentId").asLong(),
                    source.required("versionId").asLong(), source.required("revision").asInt(),
                    source.required("name").asText(), source.required("location").asText(),
                    source.required("text").asText(), hit.required("_score").asDouble()));
        }
        return sources;
    }

    private synchronized void ensureIndex() {
        if (initialized) return;
        try {
            elastic.head().uri("/{index}", index).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound absent) {
            var fields = Map.of(
                    "tenantId", Map.of("type", "long"),
                    "generation", Map.of("type", "keyword"),
                    "documentId", Map.of("type", "long"),
                    "versionId", Map.of("type", "long"),
                    "revision", Map.of("type", "integer"),
                    "name", Map.of("type", "keyword", "index", false),
                    "location", Map.of("type", "keyword", "index", false),
                    "text", Map.of("type", "text", "analyzer", "cjk"),
                    "vector", Map.of("type", "dense_vector", "index", true, "similarity", "cosine"));
            try {
                elastic.put().uri("/{index}", index).contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("settings", Map.of("number_of_shards", 1, "number_of_replicas", 0),
                                "mappings", Map.of("dynamic", "strict", "properties", fields)))
                        .retrieve().toBodilessEntity();
            } catch (HttpClientErrorException.BadRequest collision) {
                if (!collision.getResponseBodyAsString().contains("resource_already_exists_exception")) throw collision;
            }
        }
        initialized = true;
    }
}
