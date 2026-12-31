package com.helpflow.ai;

import com.helpflow.common.ApiException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Configuration
class ModelConfiguration {
    @Bean
    ModelProvider tenantModelProvider(@Value("${helpflow.ai.provider}") ModelProvider.Mode mode,
                                     @Value("${helpflow.ai.base-url}") String baseUrl,
                                     @Value("${helpflow.ai.api-key}") String key,
                                     @Value("${helpflow.ai.chat-model}") String chatName,
                                     @Value("${helpflow.ai.embedding-model}") String embeddingName,
                                     @Value("${helpflow.ai.timeout}") Duration timeout,
                                     @Value("${helpflow.ai.max-tokens}") int maxTokens,
                                     ModelSettingsMapper settings, ModelSecrets secrets, TenantChatGateway gateway) {
        return new TenantModels(modelProvider(mode, baseUrl, key, chatName, embeddingName, timeout, maxTokens),
                settings, secrets, gateway);
    }

    ModelProvider modelProvider(ModelProvider.Mode mode, String baseUrl, String key, String chatName,
                                String embeddingName, Duration timeout, int maxTokens) {
        if (mode == ModelProvider.Mode.MOCK) {
            return new MockProvider();
        }
        if (key.isBlank() || chatName.isBlank() || embeddingName.isBlank()) {
            throw new IllegalStateException("OPENAI 模式需要配置 API Key、对话模型和向量模型");
        }
        URI url = URI.create(baseUrl.strip().replaceFirst("/+$", ""));
        if (url.getHost() == null || !List.of("http", "https").contains(url.getScheme())
                || url.getRawUserInfo() != null || url.getRawQuery() != null || url.getRawFragment() != null) {
            throw new IllegalStateException("AI_BASE_URL 必须是有效的 HTTP 或 HTTPS 基础地址");
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(timeout).build();
        var blocking = new JdkClientHttpRequestFactory(http);
        blocking.setReadTimeout(timeout);
        var reactive = new JdkClientHttpConnector(http);
        reactive.setReadTimeout(timeout);
        String apiPath = url.getPath().matches(".*/v\\d+(?:beta\\d*)?") ? "" : "/v1";
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(url.toString())
                .completionsPath(apiPath + "/chat/completions")
                .embeddingsPath(apiPath + "/embeddings")
                .apiKey(key)
                .restClientBuilder(RestClient.builder().requestFactory(blocking))
                .webClientBuilder(WebClient.builder().clientConnector(reactive))
                .build();
        var embedding = new OpenAiEmbeddingModel(api, MetadataMode.EMBED,
                OpenAiEmbeddingOptions.builder().model(embeddingName).build(), retry());
        return new OpenAiProvider(url + ":" + embeddingName, embedding,
                chat(api, OpenAiChatOptions.builder().model(chatName).maxTokens(maxTokens).build()), breaker("ai-embedding"));
    }

    static ChatModel chat(OpenAiApi api, OpenAiChatOptions options) {
        var model = OpenAiChatModel.builder().openAiApi(api)
                .defaultOptions(options).retryTemplate(retry()).build();
        return new CircuitChat(model, breaker("ai-chat"));
    }

    private static RetryTemplate retry() {
        return RetryTemplate.builder().maxAttempts(2).fixedBackoff(250)
                .retryOn(TransientAiException.class).build();
    }

    private static CircuitBreaker breaker(String name) {
        return CircuitBreaker.of(name, CircuitBreakerConfig.custom().slidingWindowSize(10).minimumNumberOfCalls(5)
                .failureRateThreshold(50).waitDurationInOpenState(Duration.ofSeconds(30)).build());
    }

    private record CircuitChat(ChatModel delegate, CircuitBreaker breaker) implements ChatModel {
        @Override
        public ChatResponse call(Prompt prompt) {
            return breaker.executeSupplier(() -> delegate.call(prompt));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.defer(() -> delegate.stream(prompt)).transformDeferred(CircuitBreakerOperator.of(breaker));
        }
    }

    private record OpenAiProvider(String embeddingProfile, EmbeddingModel embedding, ChatModel model, CircuitBreaker breaker)
            implements ModelProvider {
        @Override
        public Mode mode() {
            return Mode.OPENAI;
        }

        @Override
        public List<float[]> embed(List<String> texts) {
            return breaker.executeSupplier(() -> embedBatch(texts));
        }

        private List<float[]> embedBatch(List<String> texts) {
            var output = embedding.embedForResponse(texts).getResults().stream()
                    .sorted(Comparator.comparingInt(Embedding::getIndex)).toList();
            if (output.size() != texts.size()) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "模型返回的向量数量与请求不一致");
            }
            for (int i = 0; i < output.size(); i++) {
                if (output.get(i).getIndex() != i) {
                    throw new ApiException(HttpStatus.BAD_GATEWAY, "模型返回的向量索引有误");
                }
            }
            return output.stream().map(Embedding::getOutput).toList();
        }

        @Override
        public Optional<ChatModel> chatModel() {
            return Optional.of(model);
        }
    }

    static class MockProvider implements ModelProvider {
        private static final int DIMENSIONS = 512;

        @Override
        public Mode mode() {
            return Mode.MOCK;
        }

        @Override
        public String embeddingProfile() {
            return "mock-unicode-bigram-512-v1";
        }

        @Override
        public List<float[]> embed(List<String> texts) {
            return texts.stream().map(this::vector).toList();
        }

        @Override
        public Optional<ChatModel> chatModel() {
            return Optional.empty();
        }

        private float[] vector(String text) {
            float[] embedding = new float[DIMENSIONS];
            int[] codePoints = text.toLowerCase(Locale.ROOT).codePoints()
                    .filter(Character::isLetterOrDigit).toArray();
            for (int i = 0; i < codePoints.length; i++) {
                embedding[Math.floorMod(codePoints[i] * 31, DIMENSIONS)] += 1f;
                if (i > 0) {
                    int hash = 0x9e3779b9 ^ (codePoints[i - 1] * 131 + codePoints[i]);
                    embedding[Math.floorMod(hash, DIMENSIONS)] += 2f;
                }
            }
            if (codePoints.length == 0) embedding[0] = 1f;
            return embedding;
        }
    }
}
