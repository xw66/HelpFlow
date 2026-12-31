package com.helpflow.ticket;

import java.time.Duration;
import java.time.Instant;

public enum TicketPriority {
    P1(4), P2(12), P3(24), P4(72);

    private final Duration limit;

    TicketPriority(long hours) {
        this.limit = Duration.ofHours(hours);
    }

    Instant dueAt(Instant createdAt) {
        return createdAt.plus(limit);
    }
}
