package com.helpflow.agent;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/agent/runs")
class AgentController {
    private final AgentService agent;

    AgentController(AgentService agent) {
        this.agent = agent;
    }

    @PostMapping
    ApiResponse<AgentService.Result> run(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Request request) {
        return new ApiResponse<>(agent.run(actor, request.question().strip(), request.allowTicketCreation(),
                request.allowStaffActions(), request.allowApprovalRequest()));
    }

    @GetMapping("/{id}/tools")
    ApiResponse<List<ToolLogMapper.Trace>> traces(@AuthenticationPrincipal Actor actor, @PathVariable UUID id) {
        return new ApiResponse<>(agent.traces(actor, id));
    }

    record Request(@NotBlank @Size(max = 1000) String question, boolean allowTicketCreation, boolean allowStaffActions,
                   boolean allowApprovalRequest) {}
}
