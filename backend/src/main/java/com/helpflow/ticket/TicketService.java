package com.helpflow.ticket;

import com.helpflow.agent.BusinessMapper;
import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.common.Hashes;
import com.helpflow.notification.Outbox;
import com.helpflow.user.Role;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.helpflow.ticket.TicketRecords.*;
import static com.helpflow.ticket.TicketState.*;
import static com.helpflow.user.Permission.TICKET_OPERATE;
import static com.helpflow.user.Permission.TICKET_USE;

@Service
public class TicketService {
    private final TicketMapper tickets;
    private final Outbox notifications;
    private final TicketEvidenceMapper evidence;
    private final BusinessMapper business;

    TicketService(TicketMapper tickets, Outbox notifications, TicketEvidenceMapper evidence, BusinessMapper business) {
        this.tickets = tickets;
        this.notifications = notifications;
        this.evidence = evidence;
        this.business = business;
    }

    Page list(Actor actor, TicketState state, TicketPriority priority, String q, boolean archived, boolean overdue,
              int page, int size) {
        Scope scope = scope(actor);
        Filter filter = new Filter(state, priority, q, archived, overdue, size, ((long) page - 1) * size);
        return new Page(tickets.list(scope, filter), tickets.count(scope, filter), page, size);
    }

    public Overview overview(Actor actor) {
        return tickets.overview(scope(actor));
    }

    public List<WorkItem> workItems(Actor actor) {
        actor.require(TICKET_USE);
        if (actor.role() == Role.CUSTOMER) return tickets.customerWork(actor.tenantId(), actor.userId());
        actor.require(TICKET_OPERATE);
        return tickets.assignedWork(actor.tenantId(), actor.userId());
    }

    Detail detail(Actor actor, long id, int page) {
        Ticket ticket = requireTicket(tickets.get(scope(actor), id));
        long offset = ((long) page - 1) * 50;
        long tenant = actor.tenantId();
        var comments = tickets.comments(tenant, id, offset);
        return new Detail(ticket, comments, tickets.operations(tenant, id, offset),
                evidence.list(tenant, id, comments), evidence.rating(tenant, id));
    }

    Collaboration collaboration(Actor actor, long id) {
        Collaboration state = tickets.collaboration(scope(actor), id);
        if (state == null) throw new ApiException(HttpStatus.NOT_FOUND, "工单不存在");
        return state;
    }

    public Ticket accessibleTicket(Actor actor, long id) {
        return requireTicket(tickets.get(scope(actor), id));
    }

    @Transactional
    public void requireAssistantWrite(Actor actor, long id) {
        requireAutomation(writable(tickets.lock(scope(actor), id)));
    }

    @Transactional
    public Ticket createByAgent(Actor actor, Create request, UUID key, Long linkedTicket) {
        if (linkedTicket != null) requireAssistantWrite(actor, linkedTicket);
        return create(actor, request, key);
    }

    public List<Ticket> history(Actor actor, Long customerUserId) {
        long customer = resolveCustomerUser(actor, customerUserId);
        actor.require(TICKET_USE);
        return tickets.list(new Scope(actor.tenantId(), customer), new Filter(null, null, "", false, false, 5, 0));
    }

    public List<Candidate> candidates(Actor actor) {
        actor.require(TICKET_USE);
        actor.require(TICKET_OPERATE);
        return tickets.candidates(actor.tenantId(), null);
    }

    List<Customer> customers(Actor actor, String q, Long includeUserId) {
        actor.require(TICKET_USE);
        actor.require(TICKET_OPERATE);
        return tickets.customers(actor.tenantId(), q, includeUserId);
    }

    @Transactional
    public Ticket create(Actor actor, Create request, UUID key) {
        return create(actor, request, key, List.of());
    }

    @Transactional
    public Ticket create(Actor actor, Create request, UUID key, List<TicketUpload> files) {
        Scope scope = scope(actor);
        long tenantId = actor.tenantId();
        long customerUserId = resolveCustomerUser(actor, request.customerUserId());
        Long customerId = tickets.customerId(tenantId, customerUserId);
        if (customerId == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "客户不存在");
        }
        TicketPriority priority = actor.role() == Role.CUSTOMER ? TicketPriority.P3 : request.priority();
        String subject = request.subject().strip();
        String description = request.description().strip();
        Long orderId = null;
        if (request.orderNumber() != null) {
            var order = business.order(tenantId, customerUserId, request.orderNumber());
            if (order == null) throw new ApiException(HttpStatus.NOT_FOUND, "该客户下未找到订单");
            orderId = order.id();
        }
        String hash = requestHash(customerId, priority, subject, description, orderId, files);
        Instant now = Instant.now();
        try {
            tickets.insert(tenantId, customerId, actor.userId(), subject, description, priority,
                    key.toString(), hash, now, priority.dueAt(now), orderId);
        } catch (DuplicateKeyException duplicate) {
            Creation creation = tickets.creation(tenantId, actor.userId(), key.toString());
            if (creation == null) {
                throw duplicate;
            }
            if (!hash.equals(creation.requestHash())) {
                throw new ApiException(HttpStatus.CONFLICT, "此提交标识已用于另一笔工单");
            }
            return requireTicket(tickets.lock(scope, creation.id()));
        }
        long id = tickets.creation(tenantId, actor.userId(), key.toString()).id();
        saveFiles(tenantId, id, null, files);
        audit(actor, id, "CREATED", null, NEW, "创建工单", now);
        notifications.advice(tenantId, id);
        return requireTicket(tickets.get(scope, id));
    }

    @Transactional
    Ticket edit(Actor actor, long id, Edit request) {
        Scope scope = scope(actor);
        Ticket ticket = writable(tickets.lock(scope, id));
        boolean customer = actor.role() == Role.CUSTOMER;
        if (customer && ticket.status() != NEW) {
            throw new ApiException(HttpStatus.CONFLICT, "客户可修改待分配工单");
        }
        if (!customer) {
            actor.require(TICKET_OPERATE);
        }
        if (!ticket.status().open() || ticket.status() == PENDING_APPROVAL) {
            throw new ApiException(HttpStatus.CONFLICT, "当前状态不能编辑工单");
        }
        TicketPriority priority = customer ? ticket.priority() : request.priority();
        Instant now = Instant.now();
        tickets.edit(actor.tenantId(), id, request.subject().strip(), request.description().strip(),
                priority, priority.dueAt(ticket.createdAt()), now);
        audit(actor, id, "EDITED", ticket.status(), ticket.status(), "更新工单内容与优先级", now);
        return requireTicket(tickets.get(scope, id));
    }

    @Transactional
    public Ticket adoptAdvice(Actor actor, long id, TicketPriority priority, Long assignee) {
        Scope scope = scope(actor);
        actor.require(TICKET_OPERATE);
        if (assignee != null) tickets.lockTenant(actor.tenantId());
        Ticket ticket = writable(tickets.lock(scope, id));
        if (!ticket.status().assignable()) throw new ApiException(HttpStatus.CONFLICT, "当前状态不能采纳推荐配置");
        Ticket updated = priority == ticket.priority() ? ticket
                : edit(actor, id, new Edit(ticket.subject(), ticket.description(), priority));
        return assignee == null || Objects.equals(ticket.assigneeId(), assignee)
                ? updated : assign(actor, id, assignee);
    }

    @Transactional
    public Ticket assign(Actor actor, long id, Long requestedAssignee) {
        return assign(actor, id, requestedAssignee, false);
    }

    @Transactional
    public Ticket assignByAgent(Actor actor, long id, Long requestedAssignee) {
        return assign(actor, id, requestedAssignee, true);
    }

    private Ticket assign(Actor actor, long id, Long requestedAssignee, boolean automated) {
        Scope scope = scope(actor);
        actor.require(TICKET_OPERATE);
        long tenantId = actor.tenantId();
        // Serializes assignment decisions with account maintenance for this tenant.
        tickets.lockTenant(tenantId);
        Ticket ticket = writable(tickets.lock(scope, id));
        if (automated) requireAutomation(ticket);
        if (!ticket.status().assignable()) {
            throw new ApiException(HttpStatus.CONFLICT, "当前状态不能分配工单");
        }
        List<Candidate> candidates = tickets.candidates(tenantId, requestedAssignee);
        Candidate assignee = selectAssignee(candidates);
        if (Objects.equals(ticket.assigneeId(), assignee.id())) {
            return ticket;
        }
        TicketState next = ticket.status() == NEW ? ASSIGNED : ticket.status();
        Instant now = Instant.now();
        boolean automatic = requestedAssignee == null;
        tickets.assign(tenantId, id, assignee.id(), next, now);
        tickets.addAssignment(tenantId, id, actor.userId(), ticket.assigneeId(), assignee.id(), automatic, now);
        audit(actor, id, "ASSIGNED", ticket.status(), next, (automatic ? "自动分配给 " : "分配给 ") + assignee.displayName(), now);
        notifications.notice(tenantId, assignee.id(), id, "ASSIGNMENT", "待处理工单 #" + id + "：" + ticket.subject());
        return requireTicket(tickets.get(scope, id));
    }

    @Transactional
    public Ticket notifyByAgent(Actor actor, long id) {
        Scope scope = scope(actor);
        actor.require(TICKET_OPERATE);
        Ticket ticket = writable(tickets.lock(scope, id));
        requireAutomation(ticket);
        Instant now = Instant.now();
        notifications.notice(actor.tenantId(), ticket.customerUserId(), id, "TICKET_UPDATE",
                "工单 #" + id + " 有处理进度更新，请进入工单查看。");
        audit(actor, id, "NOTIFIED", ticket.status(), ticket.status(), "通过助手提交站内通知", now);
        return ticket;
    }

    @Transactional
    public Ticket beginApproval(Actor actor, long id, boolean automated) {
        Scope scope = scope(actor);
        if (actor.role() != Role.CUSTOMER) actor.require(TICKET_OPERATE);
        Ticket ticket = writable(tickets.lock(scope, id));
        if (automated) requireAutomation(ticket);
        approvalTransition(actor, ticket, IN_PROGRESS, PENDING_APPROVAL, "提交高风险操作审批");
        return ticket;
    }

    @Transactional
    public void finishApproval(Actor actor, long id, boolean approved) {
        Scope scope = scope(actor);
        actor.require(com.helpflow.user.Permission.APPROVAL_REVIEW);
        Ticket ticket = writable(tickets.lock(scope, id));
        approvalTransition(actor, ticket, PENDING_APPROVAL, IN_PROGRESS, approved ? "审批通过" : "审批拒绝");
    }

    private void approvalTransition(Actor actor, Ticket ticket, TicketState expected, TicketState next, String description) {
        if (ticket.status() != expected) {
            throw new ApiException(HttpStatus.CONFLICT, "当前工单状态不允许此审批操作");
        }
        Instant now = Instant.now();
        tickets.changeState(actor.tenantId(), ticket.id(), next, null, null, now);
        audit(actor, ticket.id(), "APPROVAL", expected, next, description, now);
    }

    @Transactional
    Ticket takeover(Actor actor, long id, boolean enabled) {
        Scope scope = scope(actor);
        actor.require(TICKET_OPERATE);
        Ticket ticket = writable(tickets.lock(scope, id));
        if (!ticket.status().open()) {
            throw new ApiException(HttpStatus.CONFLICT, "当前状态不能切换人工接管");
        }
        if (ticket.takenOverBy() != null && ticket.takenOverBy() != actor.userId() && actor.role() != Role.TENANT_ADMIN) {
            throw new ApiException(HttpStatus.CONFLICT, "工单正在由其他客服接管");
        }
        if (enabled == (ticket.takenOverBy() != null)) return ticket;
        Instant now = Instant.now();
        tickets.takeover(actor.tenantId(), id, enabled ? actor.userId() : null, enabled ? now : null, now);
        audit(actor, id, "TAKEOVER", ticket.status(), ticket.status(), enabled ? "人工接管" : "解除人工接管", now);
        return requireTicket(tickets.get(scope, id));
    }

    private void requireAutomation(Ticket ticket) {
        if (ticket.takenOverBy() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "工单已由人工接管");
        }
    }

    static Candidate selectAssignee(List<Candidate> candidates) {
        if (candidates.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "没有符合条件的客服人员");
        }
        return candidates.getFirst();
    }

    @Transactional
    Ticket transition(Actor actor, long id, TicketState target) {
        Scope scope = scope(actor);
        boolean customer = actor.role() == Role.CUSTOMER;
        if (!customer) actor.require(TICKET_OPERATE);
        Ticket ticket = writable(tickets.lock(scope, id));
        if (customer) ticket.status().requireCustomerTransition(target);
        else ticket.status().requireOperatorTransition(target);
        Instant now = Instant.now();
        Instant resolvedAt = switch (target) {
            case RESOLVED -> now;
            case CLOSED -> ticket.resolvedAt();
            default -> null;
        };
        tickets.changeState(actor.tenantId(), id, target, resolvedAt, target == CLOSED ? now : null, now);
        String detail = customer ? (target == CLOSED ? "客户确认已解决" : "客户反馈问题仍存在并重开") : "更新处理状态";
        audit(actor, id, "STATE_CHANGED", ticket.status(), target, detail, now);
        return requireTicket(tickets.get(scope, id));
    }

    @Transactional
    public void comment(Actor actor, long id, String content, List<TicketUpload> files) {
        Ticket ticket = writable(tickets.lock(scope(actor), id));
        if (ticket.status() == CLOSED) {
            throw new ApiException(HttpStatus.CONFLICT, "工单已关闭");
        }
        String text = content.strip();
        if (text.isEmpty() && files.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "请填写留言或添加附件");
        long tenant = actor.tenantId();
        Instant now = Instant.now();
        tickets.addComment(tenant, id, actor.userId(), text, now);
        if (!files.isEmpty()) saveFiles(tenant, id, tickets.insertedComment(), files);
        tickets.touch(tenant, id, now);
        audit(actor, id, "COMMENTED", ticket.status(), ticket.status(), "新增工单留言", now);
    }

    TicketEvidenceMapper.Binary attachment(Actor actor, long ticketId, long id) {
        accessibleTicket(actor, ticketId);
        var file = evidence.download(actor.tenantId(), ticketId, id);
        if (file == null) throw new ApiException(HttpStatus.NOT_FOUND, "附件不存在");
        return file;
    }

    @Transactional
    public Rating rate(Actor actor, long id, int stars, String feedback) {
        Scope scope = scope(actor);
        if (actor.role() != Role.CUSTOMER) throw new ApiException(HttpStatus.FORBIDDEN, "仅工单客户可以评价");
        Ticket ticket = requireTicket(tickets.lock(scope, id));
        if (ticket.status() != CLOSED) throw new ApiException(HttpStatus.CONFLICT, "关闭工单后可以评价");
        if (evidence.rating(actor.tenantId(), id) != null) throw new ApiException(HttpStatus.CONFLICT, "该工单已评价");
        Instant now = Instant.now();
        evidence.rate(actor.tenantId(), id, actor.userId(), stars, feedback, now);
        return new Rating(stars, feedback, now);
    }

    private void saveFiles(long tenant, long ticketId, Long comment, List<TicketUpload> files) {
        for (TicketUpload file : files) {
            evidence.add(tenant, ticketId, comment, file.name(), file.mediaType(), file.content().length, file.content());
        }
    }

    @Transactional
    void archive(Actor actor, long id) {
        Scope scope = scope(actor);
        actor.require(TICKET_OPERATE);
        Ticket ticket = requireTicket(tickets.lock(scope, id));
        if (ticket.status() != CLOSED) {
            throw new ApiException(HttpStatus.CONFLICT, "关闭后可归档工单");
        }
        if (ticket.archivedAt() != null) {
            return;
        }
        Instant now = Instant.now();
        tickets.archive(actor.tenantId(), id, now);
        audit(actor, id, "ARCHIVED", CLOSED, CLOSED, "归档工单", now);
    }

    private long resolveCustomerUser(Actor actor, Long requestedUserId) {
        if (actor.role() == Role.CUSTOMER) {
            if (requestedUserId != null && requestedUserId != actor.userId()) {
                throw new ApiException(HttpStatus.FORBIDDEN, "只能为本人创建工单");
            }
            return actor.userId();
        }
        actor.require(TICKET_OPERATE);
        if (requestedUserId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请选择客户");
        }
        return requestedUserId;
    }

    private Scope scope(Actor actor) {
        actor.require(TICKET_USE);
        return new Scope(actor.tenantId(), actor.role() == Role.CUSTOMER ? actor.userId() : null);
    }

    private Ticket requireTicket(Ticket ticket) {
        if (ticket == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "工单不存在");
        }
        return ticket;
    }

    private Ticket writable(Ticket ticket) {
        requireTicket(ticket);
        if (ticket.archivedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "工单已归档");
        }
        return ticket;
    }

    private void audit(Actor actor, long id, String operation, TicketState from, TicketState to, String detail, Instant now) {
        tickets.audit(actor.tenantId(), id, actor.userId(), operation, from, to, detail, now);
    }

    static String requestHash(long customerId, TicketPriority priority, String subject, String description,
                              Long orderId, List<TicketUpload> files) {
        String canonical = "%d:%s:%d:%s%s".formatted(customerId, priority, subject.length(), subject, description);
        String legacyHash = Hashes.sha256(canonical);
        if (orderId == null && files.isEmpty()) return legacyHash;
        StringBuilder content = new StringBuilder(legacyHash).append(':').append(orderId);
        for (TicketUpload file : files) {
            content.append(':').append(file.name().length()).append(':').append(file.name())
                    .append(':').append(Hashes.sha256(file.content()));
        }
        return Hashes.sha256(content.toString());
    }
}
