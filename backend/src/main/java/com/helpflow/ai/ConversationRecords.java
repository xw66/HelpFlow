package com.helpflow.ai;

import com.helpflow.knowledge.KnowledgeRecords.Source;
import org.springframework.ai.chat.messages.Message;

import java.time.Instant;
import java.util.List;

public final class ConversationRecords {
    private ConversationRecords() {}

    public record Conversation(long id, Long linkedTicketId, String title, String summary, long summarizedThrough,
                               String activeTurn, Instant turnStartedAt, Instant createdAt, Instant updatedAt) {}
    public record ConversationPage(List<Conversation> items, long total, int page, int size) {}
    public record Entry(long id, String role, String content, String runId, String modelMode, String status,
                        Long createdTicketId, String sources, Long elapsedMs, Integer promptTokens, Integer completionTokens,
                        Boolean resolved, Instant createdAt, String pendingAction) {}
    public record EntryView(long id, String role, String content, String runId, String modelMode, String status,
                            Long createdTicketId, List<Source> sources, Long elapsedMs, Boolean resolved, Instant createdAt,
                            AssistantAction pendingAction) {}
    public record Turn(long conversationId, String key, Long linkedTicketId, List<Message> history, EntryView submitted) {}
}
