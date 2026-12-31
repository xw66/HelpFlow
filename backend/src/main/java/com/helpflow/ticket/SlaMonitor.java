package com.helpflow.ticket;

import com.helpflow.notification.Outbox;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Component
@EnableScheduling
class SlaMonitor {
    private final TicketMapper tickets;
    private final Outbox notifications;

    SlaMonitor(TicketMapper tickets, Outbox notifications) {
        this.tickets = tickets;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    @Transactional
    public void remindOverdueTickets() {
        Instant now = Instant.now();
        for (var ticket : tickets.lockOverdue(now)) {
            String message = "工单 #" + ticket.id() + " 已超过 SLA 时限：" + ticket.subject();
            notifications.notice(ticket.tenantId(), ticket.assigneeId(), ticket.id(), "SLA_BREACH", message);
            tickets.markReminded(ticket.tenantId(), ticket.id(), now);
            tickets.audit(ticket.tenantId(), ticket.id(), null, "SLA_BREACH", ticket.status(), ticket.status(),
                    "已提交超时提醒", now);
        }
    }
}
