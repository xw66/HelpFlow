package com.helpflow.ai;

import com.helpflow.auth.Actor;
import com.helpflow.auth.RateLimits;
import com.helpflow.common.ApiException;
import com.helpflow.common.ApiResponse;
import com.helpflow.user.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static com.helpflow.user.Permission.USER_MANAGE;

@RestController
@RequestMapping("/api/admin/model-settings")
class ModelSettingsController {
    private final ModelSettingsMapper settings;
    private final ModelProvider defaults;
    private final ModelSecrets secrets;
    private final TenantChatGateway gateway;
    private final RateLimits rates;
    private final String defaultModel;

    ModelSettingsController(ModelSettingsMapper settings, ModelProvider defaults, ModelSecrets secrets,
                            TenantChatGateway gateway, RateLimits rates,
                            @Value("${helpflow.ai.chat-model}") String defaultModel) {
        this.settings = settings;
        this.defaults = defaults;
        this.secrets = secrets;
        this.gateway = gateway;
        this.rates = rates;
        this.defaultModel = defaultModel;
    }

    @GetMapping
    ApiResponse<View> get(@AuthenticationPrincipal Actor actor) {
        requireAdmin(actor);
        return new ApiResponse<>(view(settings.find(actor.tenantId())));
    }

    @PutMapping
    @Transactional
    public ApiResponse<View> save(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Configuration input) {
        requireAdmin(actor);
        long tenant = actor.tenantId();
        settings.lockTenant(tenant);
        ModelSettingsMapper.Settings saved;
        if (input.provider() == Provider.MOCK) {
            saved = new ModelSettingsMapper.Settings(Provider.MOCK.name(), null, null, null);
        } else {
            String endpoint = endpoint(input);
            String model = model(input);
            var current = settings.find(tenant);
            String encrypted = hasNewKey(input) ? secrets.seal(tenant, endpoint, apiKey(input.apiKey()))
                    : storedKey(current, input.provider(), endpoint);
            saved = new ModelSettingsMapper.Settings(input.provider().name(), endpoint, model, encrypted);
        }
        settings.save(tenant, saved);
        return new ApiResponse<>(view(saved));
    }

    @DeleteMapping
    @Transactional
    public ApiResponse<View> reset(@AuthenticationPrincipal Actor actor) {
        requireAdmin(actor);
        settings.lockTenant(actor.tenantId());
        settings.delete(actor.tenantId());
        return new ApiResponse<>(view(null));
    }

    @PostMapping("/models")
    ApiResponse<List<String>> models(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Configuration input) {
        requireAdmin(actor);
        String endpoint = endpoint(input);
        String key = credentials(actor.tenantId(), input, endpoint);
        requireProbeBudget(actor);
        try {
            return new ApiResponse<>(gateway.models(endpoint, key));
        } catch (ApiException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "无法获取模型列表，请检查公网 API 地址和密钥，或手动输入模型 ID");
        }
    }

    @PostMapping("/test")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void test(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Configuration input) {
        requireAdmin(actor);
        String endpoint = endpoint(input);
        String key = credentials(actor.tenantId(), input, endpoint);
        String model = model(input);
        requireProbeBudget(actor);
        try {
            var answer = gateway.chat(endpoint, key, model, 64).call(new Prompt("请只回复 OK。"));
            String text = answer.getResult().getOutput().getText();
            if (text != null && !text.isBlank()) return;
        } catch (RuntimeException failure) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "对话测试失败，请检查地址、密钥和模型 ID");
        }
        throw new ApiException(HttpStatus.BAD_GATEWAY, "模型没有返回可读答复，请检查模型 ID");
    }

    private View view(ModelSettingsMapper.Settings row) {
        var connection = row == null
                ? new Current(true, defaults.mode(), null, null, defaults.mode() == ModelProvider.Mode.OPENAI ? defaultModel : null, false)
                : new Current(false, row.provider().equals("MOCK") ? ModelProvider.Mode.MOCK : ModelProvider.Mode.OPENAI,
                        row.provider(), row.baseUrl(), row.chatModel(), row.encryptedKey() != null);
        return new View(connection, Arrays.stream(Provider.values())
                .map(provider -> new Preset(provider, provider.label, provider.endpoint, provider.suggestions)).toList());
    }

    private String credentials(long tenant, Configuration input, String endpoint) {
        if (hasNewKey(input)) return apiKey(input.apiKey());
        return secrets.open(tenant, endpoint, storedKey(settings.find(tenant), input.provider(), endpoint));
    }

    private String storedKey(ModelSettingsMapper.Settings current, Provider provider, String endpoint) {
        if (current == null || !current.provider().equals(provider.name()) || !Objects.equals(current.baseUrl(), endpoint)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请输入该 API 地址的密钥");
        }
        return current.encryptedKey();
    }

    private String endpoint(Configuration input) {
        if (input.provider() == Provider.MOCK) throw new ApiException(HttpStatus.BAD_REQUEST, "请选择要连接的供应商");
        if (input.provider() != Provider.CUSTOM) return input.provider().endpoint;
        if (input.baseUrl() == null || input.baseUrl().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请输入 API 地址");
        }
        return PublicModelHttp.endpoint(input.baseUrl());
    }

    private String model(Configuration input) {
        if (input.chatModel() == null || input.chatModel().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请选择或输入对话模型 ID");
        }
        return input.chatModel().strip();
    }

    private boolean hasNewKey(Configuration input) {
        return input.apiKey() != null && !input.apiKey().isBlank();
    }

    private String apiKey(String value) {
        String key = value.strip();
        if (!key.matches("[!-~]{1,512}")) throw new ApiException(HttpStatus.BAD_REQUEST, "API 密钥格式无效");
        return key;
    }

    private void requireProbeBudget(Actor actor) {
        if (!rates.allow("model-settings:" + actor.tenantId(), 12)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "连接测试过于频繁，请稍后再试");
        }
    }

    private void requireAdmin(Actor actor) {
        actor.require(USER_MANAGE);
        if (actor.role() != Role.TENANT_ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "只有企业管理员可以管理模型");
    }

    enum Provider {
        ALIYUN("阿里云百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1", List.of("qwen-plus", "qwen-flash", "qwen-max")),
        DEEPSEEK("DeepSeek", "https://api.deepseek.com", List.of("deepseek-flash", "deepseek-v4-pro")),
        VOLCENGINE("火山方舟", "https://ark.cn-beijing.volces.com/api/v3", List.of()),
        OPENAI("OpenAI", "https://api.openai.com/v1", List.of("gpt-4.1-mini", "gpt-4o-mini")),
        CUSTOM("自定义 OpenAI 兼容 API", null, List.of()),
        MOCK("MOCK 演示", null, List.of());

        final String label;
        final String endpoint;
        final List<String> suggestions;

        Provider(String label, String endpoint, List<String> suggestions) {
            this.label = label;
            this.endpoint = endpoint;
            this.suggestions = suggestions;
        }
    }

    record Configuration(@NotNull Provider provider, @Size(max = 500) String baseUrl,
                         @Size(max = 160) String chatModel, @Size(max = 512) String apiKey) {}
    record Preset(Provider id, String name, String baseUrl, List<String> suggestedModels) {}
    record Current(boolean inherited, ModelProvider.Mode mode, String provider, String baseUrl,
                   String chatModel, boolean hasApiKey) {}
    record View(Current current, List<Preset> presets) {}
}
