package com.helpflow.workflow;

import com.helpflow.auth.Actor;
import com.helpflow.ai.ConversationService;
import com.helpflow.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.helpflow.workflow.ApprovalRecords.*;

@RestController
@RequestMapping("/api/approvals")
class ApprovalController {
    private final ApprovalService service;
    private final ConversationService conversations;

    ApprovalController(ApprovalService service, ConversationService conversations) {
        this.service = service;
        this.conversations = conversations;
    }

    @GetMapping
    ApiResponse<ApprovalPage> list(@AuthenticationPrincipal Actor actor, @RequestParam(required = false) State state,
                                   @RequestParam(defaultValue = "false") boolean actionable,
                                   @RequestParam(defaultValue = "1") @Min(1) int page,
                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return new ApiResponse<>(service.queue(actor, state, actionable, page, size));
    }

    @GetMapping("/{id}")
    ApiResponse<Approval> detail(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id) {
        return new ApiResponse<>(service.detail(actor, id));
    }

    @GetMapping("/tickets/{id}")
    ApiResponse<List<Approval>> history(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                        @RequestParam(defaultValue = "1") @Min(1) int page) {
        return new ApiResponse<>(service.history(actor, id, page));
    }

    @PostMapping("/tickets/{id}")
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Approval> apply(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                @RequestHeader(value = "Assistant-Draft-Id", required = false) @Positive Long draft,
                                @Valid @RequestBody Apply request) {
        return new ApiResponse<>(draft == null ? service.apply(actor, id, request, false)
                : conversations.confirmApproval(actor, draft, id, request));
    }

    @PostMapping("/{id}/review")
    ApiResponse<Approval> review(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                 @Valid @RequestBody Review request) {
        return new ApiResponse<>(service.review(actor, id, request));
    }
}
