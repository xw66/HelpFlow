package com.helpflow.agent;

import com.helpflow.auth.Actor;
import com.helpflow.ai.AssistantAction;
import com.helpflow.common.ApiException;
import com.helpflow.user.Role;
import com.helpflow.knowledge.KnowledgeRecords.Source;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.helpflow.user.Permission.TICKET_OPERATE;
import static com.helpflow.user.Permission.TICKET_USE;

final class AgentRunContext {
    static final String KEY = "helpflowAgentRun";
    static final int MAX_CALLS = 8;
    final UUID id = UUID.randomUUID();
    final Actor actor;
    final boolean createEnabled;
    final boolean staffEnabled;
    final boolean approvalEnabled;
    final boolean draftsEnabled;
    final Long linkedTicketId;
    final AtomicInteger calls = new AtomicInteger();
    Consumer<AgentService.Signal> events = event -> {};
    volatile List<Source> sources = List.of();
    volatile Long createdTicketId;
    volatile AssistantAction pendingAction;

    AgentRunContext(Actor actor, boolean createEnabled, boolean staffEnabled, boolean approvalEnabled) {
        this(actor, createEnabled, staffEnabled, approvalEnabled, false, null);
    }

    AgentRunContext(Actor actor, boolean createEnabled, boolean staffEnabled, boolean approvalEnabled,
                    boolean draftsEnabled, Long linkedTicketId) {
        this.actor = actor;
        this.createEnabled = createEnabled;
        this.staffEnabled = staffEnabled;
        this.approvalEnabled = approvalEnabled;
        this.draftsEnabled = draftsEnabled && actor.permissions().contains(TICKET_USE)
                && (actor.role() == Role.CUSTOMER || actor.permissions().contains(TICKET_OPERATE));
        this.linkedTicketId = linkedTicketId;
    }

    synchronized AssistantAction draft(AssistantAction action) {
        if (pendingAction != null) throw new ApiException(HttpStatus.CONFLICT, "本轮已有待确认动作");
        pendingAction = action;
        return action;
    }

    static AgentRunContext from(ToolContext context) {
        if (context == null || !(context.getContext().get(KEY) instanceof AgentRunContext run)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "工具缺少可信运行身份");
        }
        return run;
    }

    Map<String, Object> context() {
        return Map.of(KEY, this);
    }

    void emit(String event, Object value) {
        events.accept(new AgentService.Signal(event, value));
    }

    void requireCreate() {
        if (!createEnabled) throw new ApiException(HttpStatus.FORBIDDEN, "本轮未授权创建工单");
    }

    void requireStaff() {
        actor.require(TICKET_OPERATE);
        if (!staffEnabled) throw new ApiException(HttpStatus.FORBIDDEN, "本轮未授权修改工单或发送通知");
    }

    void requireApprovalRequest() {
        if (!approvalEnabled) throw new ApiException(HttpStatus.FORBIDDEN, "本轮未授权提交审批建议");
    }
}
