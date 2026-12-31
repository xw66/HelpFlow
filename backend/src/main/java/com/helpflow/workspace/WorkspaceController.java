package com.helpflow.workspace;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiResponse;
import com.helpflow.knowledge.KnowledgeDocuments;
import com.helpflow.ticket.TicketRecords.WorkItem;
import com.helpflow.ticket.TicketService;
import com.helpflow.user.Role;
import com.helpflow.workflow.ApprovalService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.helpflow.user.Permission.*;

@RestController
class WorkspaceController {
    private final TicketService tickets;
    private final ApprovalService approvals;
    private final KnowledgeDocuments knowledge;

    WorkspaceController(TicketService tickets, ApprovalService approvals, KnowledgeDocuments knowledge) {
        this.tickets = tickets;
        this.approvals = approvals;
        this.knowledge = knowledge;
    }

    @GetMapping("/api/workspace")
    ApiResponse<Summary> summary(@AuthenticationPrincipal Actor actor) {
        var permissions = actor.permissions();
        boolean customer = actor.role() == Role.CUSTOMER;
        boolean admin = actor.role() == Role.TENANT_ADMIN;
        boolean canList = permissions.contains(TICKET_USE) && (customer || permissions.contains(TICKET_OPERATE));
        List<WorkItem> items = !admin && canList ? tickets.workItems(actor) : List.of();
        Long overdue = admin && permissions.contains(TICKET_USE) ? tickets.overview(actor).overdue() : null;
        Long pending = !customer && permissions.contains(APPROVAL_REVIEW) ? approvals.pendingCount(actor, !admin) : null;
        Long failed = admin && permissions.contains(KNOWLEDGE_MANAGE) ? knowledge.failedCount(actor) : null;
        return new ApiResponse<>(new Summary(items, overdue, pending, failed));
    }

    record Summary(List<WorkItem> workItems, Long overdue, Long pendingApprovals, Long failedDocuments) {}
}
