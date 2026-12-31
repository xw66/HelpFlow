package com.helpflow.knowledge;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.common.ApiResponse;
import com.helpflow.user.Role;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.helpflow.user.Permission.*;

@RestController
@RequestMapping("/api/help/documents")
class HelpCenterController {
    private final KnowledgeMapper knowledge;

    HelpCenterController(KnowledgeMapper knowledge) {
        this.knowledge = knowledge;
    }

    @GetMapping
    ApiResponse<GuidePage> list(@AuthenticationPrincipal Actor actor, @RequestParam(defaultValue = "1") @Min(1) int page,
                               @RequestParam(defaultValue = "") @Size(max = 100) String q) {
        requireCustomer(actor);
        long tenant = actor.tenantId();
        String keyword = q.strip();
        return new ApiResponse<>(new GuidePage(knowledge.guides(tenant, keyword, ((long) page - 1) * 20),
                knowledge.guideCount(tenant, keyword), page, 20));
    }

    @GetMapping("/{id}")
    ApiResponse<GuideDetail> detail(@AuthenticationPrincipal Actor actor, @PathVariable @Positive long id,
                                    @RequestParam(defaultValue = "1") @Min(1) int page) {
        requireCustomer(actor);
        long tenant = actor.tenantId();
        var guide = knowledge.guide(tenant, id);
        if (guide == null) throw new ApiException(HttpStatus.NOT_FOUND, "帮助文档不存在");
        return new ApiResponse<>(new GuideDetail(guide,
                knowledge.guideSections(tenant, id, guide.revision(), ((long) page - 1) * 12), page, 12));
    }

    private void requireCustomer(Actor actor) {
        if (actor.role() != Role.CUSTOMER || !actor.permissions().contains(AI_USE) && !actor.permissions().contains(TICKET_USE)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "当前账号无权访问客户帮助中心");
        }
    }

    record GuidePage(List<KnowledgeMapper.Guide> items, long total, int page, int size) {}
    record GuideDetail(KnowledgeMapper.Guide document, List<KnowledgeMapper.GuideSection> sections, int page, int size) {}
}
