package com.helpflow.workflow;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class ApprovalRecords {
    private ApprovalRecords() {}

    public enum Action { REFUND, COMPENSATION, CANCEL_ORDER }
    public enum State { PENDING, APPROVED, REJECTED }

    public record Apply(@NotNull Action action,
                        @NotBlank @Pattern(regexp = "[a-zA-Z0-9-]{1,40}") String orderNumber,
                        @PositiveOrZero Long amountCents,
                        @NotBlank @Size(max = 600) String reason) {}

    public record Review(@NotNull Boolean approved, @NotBlank @Size(max = 600) String opinion) {}

    public record Approval(long id, long ticketId, long orderId, String orderNumber, Action action,
                           long amountCents, State state, long requesterId, String requesterName, Long reviewerId,
                           String reviewerName, String reason, String opinion, String executionResult,
                           Instant createdAt, Instant reviewedAt, Instant executedAt) {}

    public record ApprovalPage(List<Approval> items, long total, int page, int size) {}

    public record OrderSnapshot(long id, long amountCents, String status) {}
}
