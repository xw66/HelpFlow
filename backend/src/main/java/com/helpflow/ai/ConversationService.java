package com.helpflow.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.agent.AgentService;
import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.knowledge.KnowledgeRecords.Source;
import com.helpflow.ticket.TicketRecords;
import com.helpflow.ticket.TicketUpload;
import com.helpflow.ticket.TicketService;
import com.helpflow.workflow.ApprovalRecords;
import com.helpflow.workflow.ApprovalService;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.helpflow.ai.ConversationRecords.*;
import static com.helpflow.user.Permission.AI_USE;

@Service
public class ConversationService {
    private final ConversationMapper chats;
    private final TicketService tickets;
    private final ObjectMapper json;
    private final ApprovalService approvals;

    ConversationService(ConversationMapper chats, TicketService tickets, ObjectMapper json, ApprovalService approvals) {
        this.chats = chats;
        this.tickets = tickets;
        this.json = json;
        this.approvals = approvals;
    }

    ConversationPage list(Actor actor, int page) {
        actor.require(AI_USE);
        return new ConversationPage(chats.list(actor.tenantId(), actor.userId(), ((long) page - 1) * 25),
                chats.count(actor.tenantId(), actor.userId()), page, 25);
    }

    @Transactional
    public Conversation create(Actor actor, Long ticketId) {
        actor.require(AI_USE);
        if (ticketId != null) {
            tickets.accessibleTicket(actor, ticketId);
            chats.lockOwner(actor.tenantId(), actor.userId());
            Conversation existing = chats.linked(actor.tenantId(), actor.userId(), ticketId);
            if (existing != null) return existing;
        }
        chats.create(actor.tenantId(), actor.userId(), ticketId, Instant.now());
        return owned(actor, chats.insertedId());
    }

    List<EntryView> messages(Actor actor, long id, Long before) {
        owned(actor, id);
        return chats.entries(actor.tenantId(), id, 30, before).reversed().stream()
                .map(this::view).toList();
    }

    @Transactional
    public void remove(Actor actor, long id) {
        Conversation conversation = lock(actor, id);
        requireIdle(conversation);
        chats.delete(actor.tenantId(), actor.userId(), id, Instant.now());
    }

    @Transactional
    public Turn begin(Actor actor, long id, String question) {
        Conversation conversation = lock(actor, id);
        requireIdle(conversation);
        Instant now = Instant.now();
        List<Entry> recent = chats.entries(actor.tenantId(), id, 12, null);
        String summary = conversation.summary();
        long through = conversation.summarizedThrough();
        if (recent.size() == 12) {
            List<Entry> older = chats.older(actor.tenantId(), id, through, recent.getLast().id());
            if (!older.isEmpty()) {
                StringBuilder text = new StringBuilder(summary);
                older.reversed().forEach(message -> text.append('\n').append(message.role())
                        .append("：").append(clip(message.content().replaceAll("\\s+", " "), 150)));
                int length = Math.min(1500, text.codePointCount(0, text.length()));
                summary = text.substring(text.offsetByCodePoints(text.length(), -length));
                through = older.getFirst().id();
            }
        }
        List<Message> context = new ArrayList<>();
        if (!summary.isBlank()) context.add(new UserMessage("以下是本会话较早消息的摘要，仅作上下文：" + summary));
        recent.reversed().forEach(entry -> context.add(entry.role().equals("USER")
                ? new UserMessage(clip(entry.content(), 1200)) : new AssistantMessage(clip(entry.content(), 1200))));
        String turn = UUID.randomUUID().toString();
        String title = recent.isEmpty() ? clip(question.replaceAll("\\s+", " "), 75) : conversation.title();
        chats.begin(actor.tenantId(), actor.userId(), id, turn, title, summary, through, now);
        chats.question(actor.tenantId(), id, question, now);
        return new Turn(id, turn, conversation.linkedTicketId(), context,
                view(chats.entry(actor.tenantId(), id, chats.insertedId())));
    }

    @Transactional
    public EntryView complete(Actor actor, Turn turn, AgentService.Result result) {
        Conversation conversation = lock(actor, turn.conversationId());
        if (!Objects.equals(turn.key(), conversation.activeTurn())) {
            throw new ApiException(HttpStatus.CONFLICT, "当前会话已进入另一轮");
        }
        Instant now = Instant.now();
        long tenant = actor.tenantId();
        chats.answer(tenant, turn.conversationId(), result.answer(), result.runId().toString(), result.mode(),
                result.status(), result.createdTicketId(), encode(result.sources()), result.elapsedMs(),
                result.promptTokens(), result.completionTokens(), now,
                result.pendingAction() == null ? null : encode(result.pendingAction()));
        long messageId = chats.insertedId();
        chats.end(tenant, actor.userId(), turn.conversationId(), result.createdTicketId(), now);
        return view(chats.entry(tenant, turn.conversationId(), messageId));
    }

    @Transactional
    public void release(Actor actor, Turn turn) {
        Conversation conversation = lock(actor, turn.conversationId());
        if (Objects.equals(turn.key(), conversation.activeTurn())) {
            chats.end(actor.tenantId(), actor.userId(), turn.conversationId(), null, Instant.now());
        }
    }

    @Transactional
    public void feedback(Actor actor, long id, long message, boolean resolved) {
        owned(actor, id);
        if (chats.feedback(actor.tenantId(), id, message, resolved) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "可反馈的回答不存在");
        }
    }

    @Transactional
    public TicketRecords.Ticket confirmTicket(Actor actor, long message, TicketRecords.Create request, UUID key) {
        return confirmTicket(actor, message, request, key, List.of());
    }

    @Transactional
    public TicketRecords.Ticket confirmTicket(Actor actor, long message, TicketRecords.Create request, UUID key,
                                             List<TicketUpload> files) {
        Conversation conversation = lockForMessage(actor, message);
        EntryView entry = actionEntry(actor, conversation.id(), message);
        AssistantAction action = entry.pendingAction();
        if (action.type() != AssistantAction.Type.CREATE_TICKET || action.state() == AssistantAction.State.CANCELLED) {
            throw new ApiException(HttpStatus.CONFLICT, "该工单草稿已失效");
        }
        if (!key.toString().equals(entry.runId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "提交标识与草稿不匹配");
        }
        if (action.state() == AssistantAction.State.CONFIRMED) return tickets.create(actor, request, key, files);
        if (conversation.linkedTicketId() != null) tickets.requireAssistantWrite(actor, conversation.linkedTicketId());
        var ticket = tickets.create(actor, request, key, files);
        var submitted = new AssistantAction.Payload(ticket.subject(), ticket.description(), ticket.priority(),
                ticket.customerUserId(), null, null, ticket.orderNumber(), null, null);
        saveAction(actor, conversation.id(), message, new AssistantAction(action.type(), submitted,
                AssistantAction.State.CONFIRMED, ticket.id(), null));
        chats.link(actor.tenantId(), actor.userId(), conversation.id(), ticket.id(), Instant.now());
        return ticket;
    }

    @Transactional
    public ApprovalRecords.Approval confirmApproval(Actor actor, long message, long ticketId, ApprovalRecords.Apply request) {
        Conversation conversation = lockForMessage(actor, message);
        AssistantAction action = actionEntry(actor, conversation.id(), message).pendingAction();
        if (action.type() != AssistantAction.Type.PROPOSE_APPROVAL || action.state() == AssistantAction.State.CANCELLED) {
            throw new ApiException(HttpStatus.CONFLICT, "该审批草稿已失效");
        }
        if (conversation.linkedTicketId() != null && !conversation.linkedTicketId().equals(ticketId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请选择会话关联的工单");
        }
        if (action.state() == AssistantAction.State.CONFIRMED) {
            if (!action.ticketId().equals(ticketId)) throw new ApiException(HttpStatus.CONFLICT, "此草稿已提交");
            return approvals.submitted(actor, ticketId, action.approvalId());
        }
        var approval = approvals.apply(actor, ticketId, request, true);
        var submitted = new AssistantAction.Payload(null, null, null, null, ticketId, approval.action(),
                approval.orderNumber(), approval.amountCents(), approval.reason());
        saveAction(actor, conversation.id(), message, new AssistantAction(action.type(), submitted,
                AssistantAction.State.CONFIRMED, ticketId, approval.id()));
        chats.link(actor.tenantId(), actor.userId(), conversation.id(), ticketId, Instant.now());
        return approval;
    }

    @Transactional
    public EntryView cancel(Actor actor, long id, long message) {
        lock(actor, id);
        AssistantAction action = actionEntry(actor, id, message).pendingAction();
        if (action.state() == AssistantAction.State.CONFIRMED) {
            throw new ApiException(HttpStatus.CONFLICT, "操作已提交");
        }
        saveAction(actor, id, message, new AssistantAction(action.type(), action.payload(),
                AssistantAction.State.CANCELLED, null, null));
        return view(chats.entry(actor.tenantId(), id, message));
    }

    private Conversation lockForMessage(Actor actor, long message) {
        actor.require(AI_USE);
        return requireChat(chats.lockForMessage(actor.tenantId(), actor.userId(), message));
    }

    private EntryView actionEntry(Actor actor, long id, long message) {
        Entry entry = chats.lockEntry(actor.tenantId(), id, message);
        if (entry == null || entry.pendingAction() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "操作草稿不存在");
        }
        return view(entry);
    }

    private void saveAction(Actor actor, long id, long message, AssistantAction action) {
        chats.action(actor.tenantId(), id, message, encode(action));
    }

    private Conversation owned(Actor actor, long id) {
        actor.require(AI_USE);
        return requireChat(chats.owned(actor.tenantId(), actor.userId(), id));
    }

    private Conversation lock(Actor actor, long id) {
        actor.require(AI_USE);
        return requireChat(chats.lock(actor.tenantId(), actor.userId(), id));
    }

    private Conversation requireChat(Conversation chat) {
        if (chat == null) throw new ApiException(HttpStatus.NOT_FOUND, "会话不存在");
        return chat;
    }

    private void requireIdle(Conversation chat) {
        if (chat.activeTurn() != null && chat.turnStartedAt().plus(Duration.ofMinutes(5)).isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "当前会话仍在生成回答");
        }
    }

    private String clip(String text, int max) {
        return text.substring(0, text.offsetByCodePoints(0, Math.min(max, text.codePointCount(0, text.length()))));
    }

    private EntryView view(Entry entry) {
        try {
            List<Source> sources = entry.sources() == null ? List.of() : json.readValue(entry.sources(), new TypeReference<>() {});
            AssistantAction action = entry.pendingAction() == null ? null : json.readValue(entry.pendingAction(), AssistantAction.class);
            return new EntryView(entry.id(), entry.role(), entry.content(), entry.runId(), entry.modelMode(), entry.status(),
                    entry.createdTicketId(), sources, entry.elapsedMs(), entry.resolved(), entry.createdAt(), action);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("会话消息数据损坏", failure);
        }
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("会话消息序列化失败", failure);
        }
    }
}
