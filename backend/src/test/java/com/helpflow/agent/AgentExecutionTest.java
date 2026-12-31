package com.helpflow.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.ai.AssistantAction;
import com.helpflow.ai.ModelProvider;
import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.ticket.TicketService;
import com.helpflow.workflow.ApprovalService;
import jakarta.validation.Validation;
import com.helpflow.user.Permission;
import com.helpflow.user.Role;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AgentExecutionTest {
    private final Actor customer = new Actor(11, 31, "alpha", "演示企业", "client", "客户", Role.CUSTOMER,
            Set.of(Permission.AI_USE, Permission.TICKET_USE), "test");

    @Test
    void toolPolicyRequiresConsentAndStaffAuthority() {
        var run = new AgentRunContext(customer, false, true, false);
        assertThatThrownBy(run::requireCreate).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(run::requireStaff).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.status()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void springToolManagerFeedsScopedResultsBackToModelInMultipleRounds() {
        var business = mock(BusinessMapper.class);
        var logs = mock(ToolLogMapper.class);
        when(business.order(11, 31L, "10086")).thenReturn(new BusinessMapper.OrderView(2, "10086",
                "蓝牙音箱", "PAID", 23900, 31, Instant.now()));
        when(business.logistics(11, 31L, "10086")).thenReturn(new BusinessMapper.LogisticsView(
                "10086", null, null, "PENDING", "仓库调拨中", Instant.now()));
        var registry = new AgentToolRegistry(new SupportTools(business, null, null, null, null, null), logs, new ObjectMapper());
        var rounds = new AtomicInteger();
        ChatModel model = prompt -> {
            int round = rounds.incrementAndGet();
            return switch (round) {
                case 1 -> tool("step1", "queryOrder");
                case 2 -> {
                    assertThat(prompt.getInstructions().getLast().toString()).contains("蓝牙音箱");
                    yield tool("step2", "queryLogistics");
                }
                case 3 -> {
                    assertThat(prompt.getInstructions().getLast().toString()).contains("仓库调拨中");
                    yield new ChatResponse(List.of(new Generation(new AssistantMessage("正在调拨。"))));
                }
                default -> throw new AssertionError("Extra model round");
            };
        };
        ModelProvider models = mock(ModelProvider.class);
        when(models.forTenant(customer.tenantId())).thenReturn(models);
        when(models.mode()).thenReturn(ModelProvider.Mode.OPENAI);
        when(models.chatModel()).thenReturn(Optional.of(model));
        try {
            var outcome = new AgentService(models, registry, logs).run(customer, "订单 10086 发货了吗？", false, false, false);
            assertThat(outcome.status()).isEqualTo("COMPLETED");
            assertThat(outcome.answer()).isEqualTo("正在调拨。");
            verify(business).order(11, 31L, "10086");
            verify(business).logistics(11, 31L, "10086");
            verify(logs, times(2)).finish(eq(11L), eq(31L), anyString(), anyInt(), eq("SUCCESS"), anyString(), anyLong());
        } finally {
            registry.stop();
        }
    }

    @Test
    void openAiStreamReturnsStructuredDraftWithoutBusinessWrites() {
        var tickets = mock(TicketService.class);
        var approvals = mock(ApprovalService.class);
        var logs = mock(ToolLogMapper.class);
        var models = mock(ModelProvider.class);
        when(models.forTenant(customer.tenantId())).thenReturn(models);
        var model = mock(ChatModel.class);
        when(models.mode()).thenReturn(ModelProvider.Mode.OPENAI);
        when(models.chatModel()).thenReturn(Optional.of(model));
        var rounds = new AtomicInteger();
        when(model.stream(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            var options = (ToolCallingChatOptions) prompt.getOptions();
            assertThat(options.getToolCallbacks()).extracting(callback -> callback.getToolDefinition().name())
                    .contains("draftTicket", "draftApproval", "queryOrder")
                    .doesNotContain("createTicket", "proposeAction", "notifyUser", "assignTicket");
            if (rounds.incrementAndGet() == 1) {
                return Flux.just(tool("draft", "draftApproval",
                        """
                        {"action":"COMPENSATION","orderNumber":"10086","amountCents":1234,"reason":"配送延迟"}
                        """));
            }
            assertThat(prompt.getInstructions().getLast().toString()).contains("PROPOSE_APPROVAL", "PENDING", "1234");
            return Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("请核对后提交。")))));
        });
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            var registry = new AgentToolRegistry(new SupportTools(null, tickets, null, approvals,
                    validator.getValidator(), null), logs, new ObjectMapper());
            try {
                var result = new AgentService(models, registry, logs).stream(customer, "申请赔偿 12.34 元",
                        false, false, false, true, null, List.of(), signal -> {});
                assertThat(result.status()).isEqualTo("COMPLETED");
                assertThat(result.pendingAction().type()).isEqualTo(AssistantAction.Type.PROPOSE_APPROVAL);
                assertThat(result.pendingAction().state()).isEqualTo(AssistantAction.State.PENDING);
                assertThat(result.pendingAction().payload().amountCents()).isEqualTo(1234L);
                verifyNoInteractions(tickets, approvals);
            } finally {
                registry.stop();
            }
        }
    }

    private ChatResponse tool(String id, String name) {
        return tool(id, name, "{\"orderNumber\":\"10086\"}");
    }

    private ChatResponse tool(String id, String name, String arguments) {
        var request = new AssistantMessage.ToolCall(id, "function", name, arguments);
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("").toolCalls(List.of(request)).build())));
    }
}
