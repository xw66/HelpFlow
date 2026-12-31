package com.helpflow.ai;

import org.springframework.ai.chat.model.ChatModel;

import java.util.List;
import java.util.Optional;

public interface ModelProvider {
    enum Mode { MOCK, OPENAI }

    Mode mode();
    String embeddingProfile();
    List<float[]> embed(List<String> texts);
    Optional<ChatModel> chatModel();

    default ModelProvider forTenant(long tenantId) {
        return this;
    }
}
