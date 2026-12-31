package com.helpflow.ticket;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class TicketRecords {
    private TicketRecords() {}

    public record Ticket(long id, long customerId, long customerUserId, String customerName,
                         Long assigneeId, String assigneeName, String subject, String description,
                         TicketPriority priority, TicketState status, Instant createdAt, Instant updatedAt,
                         Instant slaDueAt, Instant resolvedAt, Instant closedAt, Instant archivedAt,
                         Long takenOverBy, String takeoverName, Instant takenOverAt, String orderNumber) {
        public boolean isOverdue() {
            Instant assessedAt = resolvedAt == null ? Instant.now() : resolvedAt;
            return assessedAt.isAfter(slaDueAt);
        }

        public Long getResolutionSeconds() {
            return resolvedAt == null ? null : java.time.Duration.between(createdAt, resolvedAt).toSeconds();
        }
    }

    public record Comment(long id, long authorId, String authorName, String content, Instant createdAt) {}

    public record Operation(long id, Long actorId, String actorName, String operation, TicketState fromStatus,
                            TicketState toStatus, String detail, Instant createdAt) {}

    public record Detail(Ticket ticket, List<Comment> comments, List<Operation> operations,
                         List<Attachment> attachments, Rating rating) {}

    public record Attachment(long id, Long commentId, String name, String mediaType, int sizeBytes) {}
    public record Rating(int stars, String feedback, Instant createdAt) {}
    public record Collaboration(String takeoverName, TicketState status, Instant updatedAt,
                                long customerUserId, String orderNumber) {}

    public record Page(List<Ticket> items, long total, int page, int size) {}

    public record Overview(long total, long open, long overdue, Long averageResolutionSeconds) {}

    public record Candidate(long id, String displayName, long openCount) {}

    public record Customer(long id, long userId, String displayName, String username) {}

    public record Create(@NotBlank @Size(max = 160) String subject,
                         @NotBlank @Size(max = 5000) String description,
                         @NotNull TicketPriority priority, @Positive Long customerUserId,
                         @Pattern(regexp = "[a-zA-Z0-9-]{1,40}") String orderNumber) {
        public Create(String subject, String description, TicketPriority priority, Long customerUserId) {
            this(subject, description, priority, customerUserId, null);
        }
    }

    public record Edit(@NotBlank @Size(max = 160) String subject,
                       @NotBlank @Size(max = 5000) String description,
                       @NotNull TicketPriority priority) {}

    public record Scope(long tenantId, Long customerUserId) {}
    public record Filter(TicketState status, TicketPriority priority, String q, boolean archived, boolean overdue,
                         int limit, long offset) {}
    public record WorkItem(long id, String subject, TicketPriority priority, TicketState status, Instant slaDueAt) {}
    public record Creation(long id, String requestHash) {}
    public record Due(long tenantId, long id, Long assigneeId, String subject, TicketState status) {}
}
