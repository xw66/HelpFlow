package com.helpflow.ai;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AiStatusController {
    private final ModelProvider models;

    AiStatusController(ModelProvider models) {
        this.models = models;
    }

    @GetMapping("/api/ai/status")
    ApiResponse<Status> status(@AuthenticationPrincipal Actor actor) {
        return new ApiResponse<>(new Status(models.forTenant(actor.tenantId()).mode()));
    }

    record Status(ModelProvider.Mode mode) {}
}
