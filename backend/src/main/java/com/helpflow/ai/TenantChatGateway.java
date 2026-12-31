package com.helpflow.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.common.ApiException;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
class TenantChatGateway {
    private static final int MAX_CATALOG_BYTES = 512 * 1024;
    private final PublicModelHttp http;
    private final ObjectMapper json;
    private final int maxTokens;

    TenantChatGateway(PublicModelHttp http, ObjectMapper json, @Value("${helpflow.ai.max-tokens}") int maxTokens) {
        this.http = http;
        this.json = json;
        this.maxTokens = maxTokens;
    }

    ChatModel chat(String endpoint, String apiKey, String model) {
        return chat(endpoint, apiKey, model, maxTokens);
    }

    ChatModel chat(String endpoint, String apiKey, String model, int tokens) {
        OpenAiApi api = OpenAiApi.builder().baseUrl(endpoint)
                .completionsPath("/chat/completions").embeddingsPath("/embeddings").apiKey(apiKey)
                .restClientBuilder(http.blocking()).webClientBuilder(http.reactive()).build();
        var options = OpenAiChatOptions.builder().model(model).maxTokens(tokens);
        if ("api.deepseek.com".equalsIgnoreCase(URI.create(endpoint).getHost())) {
            // The thinking tool protocol requires round-tripping reasoning_content.
            options.extraBody(Map.of("thinking", Map.of("type", "disabled")));
        }
        return ModelConfiguration.chat(api, options.build());
    }

    List<String> models(String endpoint, String apiKey) {
        return http.blocking().build().get().uri(endpoint + "/models")
                .headers(headers -> headers.setBearerAuth(apiKey))
                .exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw new ApiException(HttpStatus.BAD_GATEWAY, "供应商无法列出模型，请检查密钥或手动输入模型 ID");
                    }
                    byte[] body = response.getBody().readNBytes(MAX_CATALOG_BYTES + 1);
                    var catalog = body.length <= MAX_CATALOG_BYTES ? json.readValue(body, Catalog.class) : null;
                    if (catalog == null || catalog.data() == null) {
                        throw new ApiException(HttpStatus.BAD_GATEWAY, "供应商返回的模型列表无法读取，请手动输入模型 ID");
                    }
                    return catalog.data().stream().filter(Objects::nonNull).map(Model::id).filter(Objects::nonNull)
                            .filter(id -> !id.isBlank() && id.length() <= 160).distinct().sorted().limit(500).toList();
                });
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Catalog(List<Model> data) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Model(String id) {}
}
