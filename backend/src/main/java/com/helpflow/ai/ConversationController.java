package com.helpflow.ai;

import com.helpflow.agent.AgentService;
import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.common.ApiResponse;
import com.helpflow.ticket.TicketService;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.helpflow.ai.ConversationRecords.*;
import static com.helpflow.user.Permission.*;

@RestController
@RequestMapping("/api/conversations")
class ConversationController {
    private static final Logger log = LoggerFactory.getLogger(ConversationController.class);
    private final ConversationService chats;
    private final AgentService agents;
    private final TicketService tickets;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16), Thread.ofVirtual().name("assistant-", 1).factory());

    ConversationController(ConversationService chats, AgentService agents, TicketService tickets) {
        this.chats = chats;
        this.agents = agents;
        this.tickets = tickets;
    }

    @GetMapping
    ApiResponse<ConversationPage> list(@AuthenticationPrincipal Actor actor,
                                       @RequestParam(defaultValue = "1") @Min(1) int page) {
        return new ApiResponse<>(chats.list(actor, page));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Conversation> create(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Create request) {
        return new ApiResponse<>(chats.create(actor, request.ticketId()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        chats.remove(actor, id);
    }

    @GetMapping("/{id}/messages")
    ApiResponse<List<EntryView>> messages(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                         @RequestParam(required = false) @Positive Long before) {
        return new ApiResponse<>(chats.messages(actor, id, before));
    }

    @PostMapping("/{id}/messages/{message}/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void feedback(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                  @PathVariable @Positive long message, @Valid @RequestBody Feedback feedback) {
        chats.feedback(actor, id, message, feedback.resolved());
    }

    @DeleteMapping("/{id}/messages/{message}/action")
    ApiResponse<EntryView> cancel(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                  @PathVariable @Positive long message) {
        return new ApiResponse<>(chats.cancel(actor, id, message));
    }

    @PostMapping(path = "/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                      @Valid @RequestBody Stream request, HttpServletResponse response) {
        actor.require(AI_USE);
        if (request.allowTicketCreation() || request.allowApprovalRequest()) actor.require(TICKET_USE);
        if (request.allowStaffActions()) actor.require(TICKET_OPERATE);
        Turn turn = chats.begin(actor, id, request.question().strip());
        response.setHeader("X-Accel-Buffering", "no");
        SseEmitter emitter = new SseEmitter(165_000L);
        AtomicBoolean connected = new AtomicBoolean(true);
        emitter.onCompletion(() -> connected.set(false));
        emitter.onError(failure -> connected.set(false));
        emitter.onTimeout(() -> connected.set(false));
        try {
            executor.execute(() -> respond(actor, request, turn, emitter, connected));
        } catch (RejectedExecutionException busy) {
            chats.release(actor, turn);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "助手当前忙碌，请稍后重试");
        }
        return emitter;
    }

    private void respond(Actor actor, Stream request, Turn turn, SseEmitter emitter, AtomicBoolean connected) {
        try {
            send(emitter, connected, "accepted", turn.submitted());
            boolean restricted = turn.linkedTicketId() != null
                    && tickets.accessibleTicket(actor, turn.linkedTicketId()).takenOverBy() != null;
            if (restricted) send(emitter, connected, "notice", "相关工单已由人工接管，本轮仅提供查询。");
            var result = agents.stream(actor, request.question().strip(), request.allowTicketCreation() && !restricted,
                    request.allowStaffActions() && !restricted, request.allowApprovalRequest() && !restricted,
                    !restricted, turn.linkedTicketId(), turn.history(),
                    signal -> send(emitter, connected, signal.event(), signal.data()));
            EntryView saved = chats.complete(actor, turn, result);
            send(emitter, connected, "done", Map.of("message", saved, "tools", result.tools()));
        } catch (RuntimeException failure) {
            log.warn("Conversation turn failed. tenant={} chat={} cause={}", actor.tenantId(), turn.conversationId(),
                    failure.getClass().getSimpleName());
            send(emitter, connected, "failed", "本轮未能完成，请刷新记录或稍后重试。");
            chats.release(actor, turn);
        } finally {
            emitter.complete();
        }
    }

    private void send(SseEmitter emitter, AtomicBoolean connected, String name, Object data) {
        if (!connected.get()) return;
        try {
            Object payload = data instanceof String text ? Map.of("text", text) : data;
            emitter.send(SseEmitter.event().name(name).data(payload, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException disconnected) {
            connected.set(false);
        }
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    record Create(@Positive Long ticketId) {}
    record Feedback(@NotNull Boolean resolved) {}
    record Stream(@NotBlank @Size(max = 1000) String question, boolean allowTicketCreation,
                  boolean allowStaffActions, boolean allowApprovalRequest) {}
}
