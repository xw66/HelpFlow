package com.helpflow.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.common.ApiException;
import jakarta.annotation.PreDestroy;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
class AgentToolRegistry {
    private static final Set<String> STAFF = Set.of("assignTicket", "notifyUser");
    private static final Set<String> AUDIT_IDS = Set.of("id", "ticketId", "customerUserId", "assigneeId", "approvalId");
    private static final Set<String> AUDIT_CODES = Set.of("status", "priority", "channel", "type", "state", "action");
    private final List<ToolCallback> tools;
    private final ToolLogMapper logs;
    private final ObjectMapper json;
    private final java.util.concurrent.ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    AgentToolRegistry(SupportTools support, ToolLogMapper logs, ObjectMapper json) {
        this.logs = logs;
        this.json = json;
        this.tools = Arrays.stream(ToolCallbacks.from(support)).map(GuardedTool::new)
                .map(ToolCallback.class::cast).toList();
    }

    List<ToolCallback> allowed(AgentRunContext run) {
        return tools.stream().filter(tool -> {
            String name = tool.getToolDefinition().name();
            if (name.equals("createTicket")) return run.createEnabled;
            if (name.equals("proposeAction")) return run.approvalEnabled;
            if (name.equals("draftTicket")) return run.draftsEnabled && !run.createEnabled;
            if (name.equals("draftApproval")) return run.draftsEnabled && !run.approvalEnabled;
            return !STAFF.contains(name) || run.staffEnabled;
        }).toList();
    }

    JsonNode call(AgentRunContext run, String name, Map<String, ?> arguments) {
        var tool = allowed(run).stream().filter(candidate -> candidate.getToolDefinition().name().equals(name))
                .findFirst().orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "工具未获授权"));
        return parse(tool.call(encode(arguments), new ToolContext(run.context())));
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }

    private final class GuardedTool implements ToolCallback {
        private final ToolCallback delegate;

        private GuardedTool(ToolCallback delegate) {
            this.delegate = delegate;
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return delegate.getToolDefinition();
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return delegate.getToolMetadata();
        }

        @Override
        public String call(String input) {
            return call(input, null);
        }

        @Override
        public String call(String input, ToolContext context) {
            AgentRunContext run = AgentRunContext.from(context);
            int ordinal = run.calls.incrementAndGet();
            if (ordinal > AgentRunContext.MAX_CALLS) {
                return problem("LIMIT", "本轮工具调用次数已用完");
            }
            String name = getToolDefinition().name();
            long started = System.nanoTime();
            long tenant = run.actor.tenantId();
            long user = run.actor.userId();
            String id = run.id.toString();
            String parameters;
            try {
                parameters = encode(sanitize(parse(input)));
            } catch (IllegalArgumentException invalid) {
                logs.begin(tenant, user, id, ordinal, name, "{}");
                return failure(run, ordinal, started, "INVALID_ARGUMENT", "工具参数无法解析");
            }
            logs.begin(tenant, user, id, ordinal, name, parameters);
            run.emit("tool", Map.of("ordinal", ordinal, "name", name, "status", "RUNNING"));
            var result = workers.submit(() -> parse(delegate.call(input, context)));
            try {
                JsonNode data = result.get(8, TimeUnit.SECONDS);
                logs.finish(tenant, user, id, ordinal, "SUCCESS", encode(sanitize(data)), elapsed(started));
                run.emit("tool", Map.of("ordinal", ordinal, "name", name, "status", "SUCCESS"));
                return encode(Map.of("ok", true, "data", data));
            } catch (TimeoutException timeout) {
                result.cancel(true);
                return failure(run, ordinal, started, "TIMEOUT", "工具执行超时。若涉及写入，请核对实际业务状态");
            } catch (InterruptedException interrupted) {
                result.cancel(true);
                Thread.currentThread().interrupt();
                return failure(run, ordinal, started, "INTERRUPTED", "工具调用已中止");
            } catch (ExecutionException error) {
                Throwable cause = error.getCause();
                while (cause.getCause() != null && !(cause instanceof ApiException)) cause = cause.getCause();
                if (cause instanceof ApiException problem) {
                    String status = problem.status() == HttpStatus.FORBIDDEN ? "DENIED" : "REJECTED";
                    return failure(run, ordinal, started, status, problem.getMessage());
                }
                return failure(run, ordinal, started, "FAILED", "工具执行失败，请联系人工客服");
            }
        }
    }

    private String failure(AgentRunContext run, int ordinal, long started, String status, String message) {
        String error = problem(status, message);
        logs.finish(run.actor.tenantId(), run.actor.userId(), run.id.toString(), ordinal, status, error, elapsed(started));
        run.emit("tool", Map.of("ordinal", ordinal, "status", status));
        return error;
    }

    private String problem(String code, String message) {
        return encode(Map.of("ok", false, "code", code, "message", message));
    }

    private long elapsed(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private JsonNode sanitize(JsonNode input) {
        var result = json.createObjectNode();
        if (input.isArray()) {
            result.put("count", input.size());
            return result;
        }
        for (String field : AUDIT_IDS) {
            JsonNode value = input.path(field);
            if (value.isIntegralNumber()) result.set(field, value);
        }
        for (String field : AUDIT_CODES) {
            JsonNode value = input.path(field);
            if (value.asText().matches("[A-Z_0-9]{1,24}")) result.set(field, value);
        }
        String number = input.path("orderNumber").asText();
        if (number.matches("[a-zA-Z0-9-]{1,40}")) {
            result.put("orderNumber", "****" + number.substring(Math.max(0, number.length() - 4)));
        }
        for (String field : List.of("subject", "description", "query")) {
            if (input.path(field).isTextual()) result.put(field + "Length", input.path(field).asText().length());
        }
        return result;
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("工具结果序列化失败", error);
        }
    }

    private JsonNode parse(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("工具数据不是有效 JSON", error);
        }
    }
}
