package com.helpflow.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.InetAddress;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TenantModelSettingsTest {
    private static final String ENDPOINT = "https://gateway.example.com/api/v3";
    private final ModelSecrets secrets = new ModelSecrets("fixture-secret-for-settings-at-least-32-bytes");

    @Test
    void validatesPublicHttpsAndPreservesCompatibleVersionedPaths() throws Exception {
        assertThat(PublicModelHttp.endpoint("https://GATEWAY.example.com:443/api/v3/chat/completions/")).isEqualTo(ENDPOINT);
        assertThat(PublicModelHttp.endpoint("https://gateway.example.com")).isEqualTo("https://gateway.example.com/v1");
        for (String value : List.of("http://gateway.example.com", "https://127.0.0.1", "https://localhost",
                "https://[::1]", "https://user@gateway.example.com", "https://gateway.example.com/v1?key=value")) {
            assertThatThrownBy(() -> PublicModelHttp.endpoint(value)).isInstanceOf(ApiException.class);
        }
        for (String ip : List.of("127.0.0.1", "172.20.0.2", "10.0.0.1", "169.254.169.254", "100.64.0.4", "192.168.0.1", "::1")) {
            assertThat(PublicModelHttp.isPublic(InetAddress.getByName(ip))).isFalse();
        }
        assertThat(PublicModelHttp.isPublic(InetAddress.getByName("8.8.8.8"))).isTrue();
    }

    @Test
    void credentialsAreEncryptedAndBoundToTheTenantAndEndpoint() {
        String key = "fixture-api-key";
        String encrypted = secrets.seal(11, ENDPOINT, key);
        assertThat(encrypted).doesNotContain(key).isNotEqualTo(secrets.seal(11, ENDPOINT, key));
        assertThat(secrets.open(11, ENDPOINT, encrypted)).isEqualTo(key);
        assertThatThrownBy(() -> secrets.open(12, ENDPOINT, encrypted)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> secrets.open(11, "https://unexpected.example.com", encrypted))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void tenantOverridesAreAppliedImmediatelyWithoutChangingEmbeddingProfiles() {
        var store = mock(ModelSettingsMapper.class);
        var gateway = mock(TenantChatGateway.class);
        var defaults = new ModelConfiguration.MockProvider();
        var chat = mock(ChatModel.class);
        when(gateway.chat(ENDPOINT, "fixture-key", "first-model")).thenReturn(chat);
        var active = new ModelSettingsMapper.Settings("CUSTOM", ENDPOINT, "first-model", secrets.seal(11, ENDPOINT, "fixture-key"));
        when(store.find(11)).thenReturn(active);
        var routed = new TenantModels(defaults, store, secrets, gateway);

        var tenant = routed.forTenant(11);
        assertThat(tenant.chatModel()).contains(chat);
        assertThat(routed.forTenant(11)).isSameAs(tenant);
        assertThat(routed.forTenant(12)).isSameAs(defaults);
        assertThat(tenant.embeddingProfile()).isEqualTo(defaults.embeddingProfile());
        assertThat(tenant.embed(List.of("配送")).getFirst()).containsExactly(defaults.embed(List.of("配送")).getFirst());
        when(store.find(11)).thenReturn(null);
        assertThat(routed.forTenant(11)).isSameAs(defaults);
    }

    @Test
    void loadsModelIdsFromTheSelectedApiPrefixWithBearerAuthentication() {
        var http = mock(PublicModelHttp.class);
        var client = RestClient.builder();
        var server = MockRestServiceServer.bindTo(client).build();
        when(http.blocking()).thenReturn(client);
        server.expect(requestTo(ENDPOINT + "/models"))
                .andExpect(header("Authorization", "Bearer fixture-key"))
                .andRespond(withSuccess("""
                        {"data":[{"id":"z-model","owned_by":"fixture"},{"id":"a-model"},{"id":"a-model"},{"id":null}],"object":"list"}
                        """, APPLICATION_JSON));
        var gateway = new TenantChatGateway(http, new ObjectMapper(), 128);
        assertThat(gateway.models(ENDPOINT, "fixture-key")).containsExactly("a-model", "z-model");
        server.verify();
    }

    @Test
    void buildsDeepSeekChatRequestsThatCanContinueAfterToolCalls() {
        var http = mock(PublicModelHttp.class);
        var client = RestClient.builder();
        var server = MockRestServiceServer.bindTo(client).build();
        when(http.blocking()).thenReturn(client);
        when(http.reactive()).thenReturn(WebClient.builder());
        String endpoint = "https://api.deepseek.com";
        server.expect(requestTo(endpoint + "/chat/completions"))
                .andExpect(header("Authorization", "Bearer fixture-key"))
                .andExpect(jsonPath("$.model").value("deepseek-flash"))
                .andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andRespond(withSuccess("""
                        {"id":"fixture","object":"chat.completion","created":1,"model":"deepseek-flash",
                          "choices":[{"index":0,"message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}]}
                        """, APPLICATION_JSON));
        var gateway = new TenantChatGateway(http, new ObjectMapper(), 128);
        var options = ToolCallingChatOptions.builder().internalToolExecutionEnabled(false).build();
        var answer = gateway.chat(endpoint, "fixture-key", "deepseek-flash").call(new Prompt("test", options));
        assertThat(answer.getResult().getOutput().getText()).isEqualTo("OK");
        server.verify();
    }
}
