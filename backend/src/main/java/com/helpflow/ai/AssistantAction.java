package com.helpflow.ai;

import com.helpflow.ticket.TicketPriority;
import com.helpflow.workflow.ApprovalRecords.Action;

public record AssistantAction(Type type, Payload payload, State state, Long ticketId, Long approvalId) {
    public enum Type { CREATE_TICKET, PROPOSE_APPROVAL }
    public enum State { PENDING, CONFIRMED, CANCELLED }

    public record Payload(String subject, String description, TicketPriority priority, Long customerUserId,
                          Long ticketId, Action action, String orderNumber, Long amountCents, String reason) {}

    public static AssistantAction pending(Type type, Payload payload) {
        return new AssistantAction(type, payload, State.PENDING, null, null);
    }
}
