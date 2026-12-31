package com.helpflow.ticket;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpflow.agent.BusinessMapper;
import com.helpflow.knowledge.KnowledgeMapper;
import com.helpflow.knowledge.KnowledgeRecords.Visibility;
import com.helpflow.notification.Outbox;
import com.helpflow.user.AccountMapper;
import com.helpflow.workflow.ApprovalMapper;
import com.helpflow.workflow.ApprovalRecords.Action;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.helpflow.ticket.TicketState.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.time.temporal.ChronoUnit.HOURS;
import static java.time.temporal.ChronoUnit.MINUTES;

@Component
@Order(30)
class DemoSupportData implements ApplicationRunner {
    private final AccountMapper accounts;
    private final BusinessMapper orders;
    private final TicketMapper tickets;
    private final TicketEvidenceMapper evidence;
    private final ApprovalMapper approvals;
    private final KnowledgeMapper knowledge;
    private final Outbox events;
    private final ObjectMapper json;
    private final boolean enabled;

    DemoSupportData(AccountMapper accounts, BusinessMapper orders, TicketMapper tickets, TicketEvidenceMapper evidence,
                    ApprovalMapper approvals, KnowledgeMapper knowledge, Outbox events, ObjectMapper json,
                    @Value("${helpflow.auth.demo-password}") String password) {
        this.accounts = accounts;
        this.orders = orders;
        this.tickets = tickets;
        this.evidence = evidence;
        this.approvals = approvals;
        this.knowledge = knowledge;
        this.events = events;
        this.json = json;
        this.enabled = !password.isBlank();
    }

    @Override
    @Transactional(rollbackFor = IOException.class)
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) return;
        try (var input = new ClassPathResource("demo/support-history.json").getInputStream()) {
            List<History> histories = json.readValue(input, new TypeReference<>() {});
            Instant now = Instant.now().truncatedTo(MINUTES);
            for (History history : histories) seed(history, now);
        }
    }

    private void seed(History history, Instant now) {
        long tenantId = accounts.lockTenantByCode(history.tenant());
        long agent = accounts.userId(tenantId, "agent");
        String anchor = ticketKey(history.orders().getFirst().number());
        // The first case and the rest of the history commit together. Archiving keeps its request key.
        if (tickets.creation(tenantId, agent, anchor) != null) return;

        long customer = accounts.userId(tenantId, "customer");
        Tenant tenant = new Tenant(tenantId, history.tenant(), agent, customer, tickets.customerId(tenantId, customer));
        for (Purchase order : history.orders()) seedOrder(tenant, order, now);

        long admin = accounts.userId(tenantId, "admin");
        for (Guide guide : history.guides()) {
            knowledge.addDocument(tenantId, admin, guide.name(), guide.visibility(), now);
            knowledge.addVersion(tenantId, knowledge.lastInsertId(), 1, guide.name(), guide.content().getBytes(UTF_8), now);
            events.index(tenantId, knowledge.lastInsertId());
        }
    }

    private void seedOrder(Tenant tenant, Purchase order, Instant now) {
        Instant ordered = now.minus(order.hoursAgo(), HOURS);
        Instant logisticsAt = ordered.plus(order.delivery().updateAfterHours, HOURS);
        orders.seedOrder(tenant.code(), order.number(), order.item(), order.amountCents(), order.delivery().name(),
                ordered, logisticsAt);
        orders.seedLogistics(tenant.code(), order.number(), order.carrier(),
                order.carrier() == null ? null : "HF" + order.number().replace("-", ""),
                order.delivery().logisticsStatus, order.logistics(), logisticsAt);
        if (order.support() != null) {
            long orderId = orders.order(tenant.id(), tenant.customer(), order.number()).id();
            seedCase(tenant, orderId, ticketKey(order.number()), order.support(), now);
        }
    }

    private void seedCase(Tenant tenant, long orderId, String key, SupportCase support, Instant now) {
        long tenantId = tenant.id();
        long agent = tenant.agent();
        Instant created = now.minus(support.hoursAgo(), HOURS);
        String hash = TicketService.requestHash(tenant.customerId(), support.priority(), support.subject(),
                support.description(), orderId, List.of());
        tickets.insert(tenantId, tenant.customerId(), agent, support.subject(), support.description(), support.priority(),
                key, hash, created, support.priority().dueAt(created), orderId);
        long id = tickets.creation(tenantId, agent, key).id();
        tickets.audit(tenantId, id, agent, "CREATED", null, NEW, "创建工单", created);
        if (support.state() == NEW) return;

        Instant assigned = created.plus(10, MINUTES);
        tickets.assign(tenantId, id, agent, ASSIGNED, assigned);
        tickets.addAssignment(tenantId, id, agent, null, agent, false, assigned);
        tickets.audit(tenantId, id, agent, "ASSIGNED", NEW, ASSIGNED, "客服认领工单", assigned);
        if (support.state() == ASSIGNED) return;

        changeState(tenantId, id, agent, ASSIGNED, IN_PROGRESS, assigned.plus(5, MINUTES), null, "开始处理");
        Instant replied = created.plus(support.replyMinutes(), MINUTES);
        tickets.addComment(tenantId, id, agent, support.reply(), replied);
        tickets.touch(tenantId, id, replied);

        if (support.state() == WAITING_CUSTOMER) {
            changeState(tenantId, id, agent, IN_PROGRESS, WAITING_CUSTOMER, replied, null, "等待客户补充信息");
        } else if (support.state() == PENDING_APPROVAL) {
            var request = support.approval();
            approvals.submit(tenantId, id, orderId, tenant.customer(), request.action(), request.amountCents(),
                    request.reason(), replied);
            tickets.changeState(tenantId, id, PENDING_APPROVAL, null, null, replied);
            tickets.audit(tenantId, id, tenant.customer(), "APPROVAL", IN_PROGRESS, PENDING_APPROVAL, "提交审批申请", replied);
        } else if (!support.state().open()) {
            Instant resolved = replied.plus(support.resolutionHours(), HOURS);
            changeState(tenantId, id, agent, IN_PROGRESS, RESOLVED, resolved, resolved, "客服确认已解决");
            if (support.state() == CLOSED) {
                Instant closed = resolved.plus(2, HOURS);
                changeState(tenantId, id, tenant.customer(), RESOLVED, CLOSED, closed, resolved, "客户确认已解决");
                if (support.rating() != null) {
                    evidence.rate(tenantId, id, tenant.customer(), support.rating().stars(), support.rating().feedback(),
                            closed.plus(30, MINUTES));
                }
            }
        }
    }

    private void changeState(long tenant, long ticket, long actor, TicketState from, TicketState to,
                             Instant when, Instant resolved, String detail) {
        tickets.changeState(tenant, ticket, to, resolved, to == CLOSED ? when : null, when);
        tickets.audit(tenant, ticket, actor, "STATE_CHANGED", from, to, detail, when);
    }

    private static String ticketKey(String number) {
        return UUID.nameUUIDFromBytes(("helpflow-support-history:" + number).getBytes(UTF_8)).toString();
    }

    private record Tenant(long id, String code, long agent, long customer, long customerId) {}
    private record History(String tenant, List<Purchase> orders, List<Guide> guides) {}
    private record Purchase(String number, String item, long amountCents, int hoursAgo, Delivery delivery, String carrier,
                            String logistics, SupportCase support) {}
    private record SupportCase(String subject, String description, TicketPriority priority, TicketState state,
                               int hoursAgo, int replyMinutes, String reply, int resolutionHours,
                               Rating rating, ApprovalRequest approval) {}
    private record Rating(int stars, String feedback) {}
    private record ApprovalRequest(Action action, long amountCents, String reason) {}
    private record Guide(String name, Visibility visibility, String content) {}

    private enum Delivery {
        PAID("PENDING", 1), SHIPPED("IN_TRANSIT", 6), DELIVERED("DELIVERED", 30);

        private final String logisticsStatus;
        private final int updateAfterHours;

        Delivery(String logisticsStatus, int updateAfterHours) {
            this.logisticsStatus = logisticsStatus;
            this.updateAfterHours = updateAfterHours;
        }
    }
}
