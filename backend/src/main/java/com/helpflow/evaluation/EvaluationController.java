package com.helpflow.evaluation;

import com.helpflow.ai.ModelProvider;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import static com.helpflow.user.Permission.USER_MANAGE;

@RestController
@RequestMapping("/api/evaluations")
class EvaluationController {
    private final EvaluationMapper evaluations;
    private final ModelProvider models;
    private final ObjectMapper json;

    EvaluationController(EvaluationMapper evaluations, ModelProvider models, ObjectMapper json) {
        this.evaluations = evaluations;
        this.models = models;
        this.json = json;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ApiResponse<Map<String, Long>> save(@AuthenticationPrincipal Actor actor, @Valid @RequestBody Report report)
            throws JsonProcessingException {
        actor.require(USER_MANAGE);
        evaluations.save(actor.tenantId(), actor.userId(), models.forTenant(actor.tenantId()).mode().name(), report.datasetVersion(),
                report.ragCases(), report.agentCases(), json.writeValueAsString(report.metrics()));
        return new ApiResponse<>(Map.of("id", evaluations.insertedId()));
    }

    @GetMapping
    ApiResponse<List<EvaluationMapper.Result>> list(@AuthenticationPrincipal Actor actor,
                                                   @RequestParam(defaultValue = "1") @Min(1) int page) {
        actor.require(USER_MANAGE);
        return new ApiResponse<>(evaluations.list(actor.tenantId(), ((long) page - 1) * 20));
    }

    record Report(@NotBlank @jakarta.validation.constraints.Size(max = 80) String datasetVersion,
                  @Min(1) @Max(10000) int ragCases, @Min(1) @Max(10000) int agentCases,
                  @NotEmpty @jakarta.validation.constraints.Size(max = 30) Map<String, Number> metrics) {}
}
