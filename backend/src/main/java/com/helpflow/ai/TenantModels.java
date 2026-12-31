package com.helpflow.ai;

import org.springframework.ai.chat.model.ChatModel;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

final class TenantModels implements ModelProvider {
    private final ModelProvider defaults;
    private final ModelSettingsMapper settings;
    private final ModelSecrets secrets;
    private final TenantChatGateway gateway;
    private final ConcurrentHashMap<Long, Active> sessions = new ConcurrentHashMap<>();

    TenantModels(ModelProvider defaults, ModelSettingsMapper settings, ModelSecrets secrets, TenantChatGateway gateway) {
        this.defaults = defaults;
        this.settings = settings;
        this.secrets = secrets;
        this.gateway = gateway;
    }

    @Override
    public ModelProvider forTenant(long tenantId) {
        var row = settings.find(tenantId);
        if (row == null) {
            sessions.remove(tenantId);
            return defaults;
        }
        return sessions.compute(tenantId, (tenant, previous) -> {
            if (previous != null && previous.settings().equals(row)) return previous;
            var chat = row.provider().equals("MOCK") ? Optional.<ChatModel>empty()
                    : Optional.of(gateway.chat(row.baseUrl(), secrets.open(tenant, row.baseUrl(), row.encryptedKey()), row.chatModel()));
            return new Active(row, new OverrideChat(defaults, chat));
        }).provider();
    }

    @Override public Mode mode() { return defaults.mode(); }
    @Override public String embeddingProfile() { return defaults.embeddingProfile(); }
    @Override public List<float[]> embed(List<String> texts) { return defaults.embed(texts); }
    @Override public Optional<ChatModel> chatModel() { return defaults.chatModel(); }

    private record Active(ModelSettingsMapper.Settings settings, ModelProvider provider) {}

    private record OverrideChat(ModelProvider defaults, Optional<ChatModel> chatModel) implements ModelProvider {
        @Override public Mode mode() { return chatModel.isPresent() ? Mode.OPENAI : Mode.MOCK; }
        @Override public String embeddingProfile() { return defaults.embeddingProfile(); }
        @Override public List<float[]> embed(List<String> texts) { return defaults.embed(texts); }
    }
}
