package com.helpflow.ai;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.model.MessageAggregator;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.ai.chat.model.ChatResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelProviderProtocolTest {
    @Test
    void passesVersionedBasePathAndReadsRealProtocolResponses() throws Exception {
        String token = UUID.randomUUID().toString();
        var upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/compatible-mode/v1/embeddings", ex -> json(ex, token, """
                {"object":"list","model":"embedding-fixture","data":[
                  {"object":"embedding","index":1,"embedding":[0.0,1.0]},
                  {"object":"embedding","index":0,"embedding":[1.0,0.0]}
                ],"usage":{"prompt_tokens":2,"total_tokens":2}}
                """));
        upstream.createContext("/compatible-mode/v1/chat/completions", ex -> json(ex, token, """
                {"id":"fixture","object":"chat.completion","created":1,"model":"chat-fixture",
                  "choices":[{"index":0,"message":{"role":"assistant","content":"fixture answer"},"finish_reason":"stop"}],
                  "usage":{"prompt_tokens":3,"completion_tokens":2,"total_tokens":5}}
                """));
        upstream.start();
        try {
            var models = new ModelConfiguration().modelProvider(ModelProvider.Mode.OPENAI,
                    "http://127.0.0.1:" + upstream.getAddress().getPort() + "/compatible-mode/v1", token,
                    "chat-fixture", "embedding-fixture", Duration.ofSeconds(5), 120);
            var vectors = models.embed(List.of("first", "second"));
            assertThat(vectors.getFirst()).containsExactly(1f, 0f);
            assertThat(vectors.getLast()).containsExactly(0f, 1f);
            var response = models.chatModel().orElseThrow().call(new Prompt("test"));
            assertThat(response.getResult().getOutput().getText()).isEqualTo("fixture answer");
            assertThat(response.getMetadata().getUsage().getTotalTokens()).isEqualTo(5);
        } finally {
            upstream.stop(0);
        }
    }

    private static void json(HttpExchange exchange, String token, String body) throws IOException {
        try (exchange) {
            if (!("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(401, -1);
                return;
            }
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    @Test
    void streamsProviderDeltasBeforeTheFinalResponse() throws Exception {
        String token = UUID.randomUUID().toString();
        var upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, 0);
                try (var output = exchange.getResponseBody()) {
                    for (String text : List.of("第一段", "第二段")) {
                        String chunk = "data: {\"id\":\"fixture\",\"object\":\"chat.completion.chunk\",\"created\":1,"
                                + "\"model\":\"chat-fixture\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\","
                                + "\"content\":\"" + text + "\"},\"finish_reason\":null}]}\n\n";
                        output.write(chunk.getBytes(StandardCharsets.UTF_8));
                        output.flush();
                    }
                    output.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
                }
            }
        });
        upstream.start();
        try {
            var models = new ModelConfiguration().modelProvider(ModelProvider.Mode.OPENAI,
                    "http://127.0.0.1:" + upstream.getAddress().getPort(), token,
                    "chat-fixture", "embedding-fixture", Duration.ofSeconds(5), 120);
            var result = new AtomicReference<ChatResponse>();
            var chunks = new MessageAggregator().aggregate(
                            models.chatModel().orElseThrow().stream(new Prompt("测试")), result::set)
                    .filter(chunk -> chunk.getResult() != null)
                    .map(chunk -> chunk.getResult().getOutput().getText())
                    .collectList().block(Duration.ofSeconds(8));
            assertThat(chunks).contains("第一段", "第二段");
            assertThat(result.get().getResult().getOutput().getText()).isEqualTo("第一段第二段");
        } finally {
            upstream.stop(0);
        }
    }

    @Test
    void retriesTransientProviderFailuresAndThenOpensTheCircuit() throws Exception {
        var failedRequests = new AtomicInteger();
        var upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/v1/embeddings", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                failedRequests.incrementAndGet();
                exchange.sendResponseHeaders(503, -1);
            }
        });
        upstream.start();
        try {
            var models = new ModelConfiguration().modelProvider(ModelProvider.Mode.OPENAI,
                    "http://127.0.0.1:" + upstream.getAddress().getPort(), UUID.randomUUID().toString(),
                    "chat-fixture", "embedding-fixture", Duration.ofSeconds(3), 120);
            for (int i = 0; i < 5; i++) {
                assertThatThrownBy(() -> models.embed(List.of("text"))).isInstanceOf(RuntimeException.class);
            }
            assertThat(failedRequests).hasValue(10);
            assertThatThrownBy(() -> models.embed(List.of("text"))).isInstanceOf(CallNotPermittedException.class);
            assertThat(failedRequests).hasValue(10);
        } finally {
            upstream.stop(0);
        }
    }
}
