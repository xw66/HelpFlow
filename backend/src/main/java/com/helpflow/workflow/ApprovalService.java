package com.helpflow.workflow;

import com.helpflow.agent.BusinessMapper;
import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.ticket.TicketService;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static com.helpflow.user.Permission.APPROVAL_REVIEW;
import static com.helpflow.workflow.ApprovalRecords.*;

@Service
public class ApprovalService {
    private final ApprovalMapper approvals;
    private final TicketService tickets;
    private final BusinessMapper orders;
    private final Validator validation;

    ApprovalService(ApprovalMapper approvals, TicketService tickets, BusinessMapper orders, Validator validation) {
        this.approvals = approvals;
        this.tickets = tickets;
        this.orders = orders;
        this.validation = validation;
    }

    ApprovalPage queue(Actor actor, State state, boolean actionable, int page, int size) {
        actor.require(APPROVAL_REVIEW);
        long tenant = actor.tenantId();
        Long reviewer = actionable ? actor.userId() : null;
        State filter = actionable ? State.PENDING : state;
        return new ApprovalPage(approvals.queue(tenant, filter, reviewer, size, ((long) page - 1) * size),
                approvals.count(tenant, filter, reviewer), page, size);
    }

    public long pendingCount(Actor actor, boolean actionable) {
        actor.require(APPROVAL_REVIEW);
        return approvals.count(actor.tenantId(), State.PENDING, actionable ? actor.userId() : null);
    }

    Approval detail(Actor actor, long id) {
        actor.require(APPROVAL_REVIEW);
        return requireApproval(approvals.detail(actor.tenantId(), id));
    }

    List<Approval> history(Actor actor, long ticket, int page) {
        tickets.accessibleTicket(actor, ticket);
        return approvals.ticketHistory(actor.tenantId(), ticket, ((long) page - 1) * 50);
    }

    public Approval submitted(Actor actor, long ticket, long id) {
        tickets.accessibleTicket(actor, ticket);
        Approval approval = requireApproval(approvals.lock(actor.tenantId(), id));
        if (approval.ticketId() != ticket || approval.requesterId() != actor.userId()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "审批申请不存在");
        }
        return approval;
    }

    @Transactional
    public Approval apply(Actor actor, long ticketId, Apply request, boolean automated) {
        if (!validation.validate(request).isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "审批申请参数有误");
        var ticket = tickets.beginApproval(actor, ticketId, automated);
        long tenant = actor.tenantId();
        var order = orders.order(tenant, ticket.customerUserId(), request.orderNumber());
        if (order == null) throw new ApiException(HttpStatus.NOT_FOUND, "该客户下未找到订单");
        long amount = amount(request.action(), request.amountCents(), order.amountCents(), order.status());
        approvals.submit(tenant, ticketId, order.id(), actor.userId(), request.action(), amount,
                request.reason().strip(), Instant.now());
        return requireApproval(approvals.detail(tenant, approvals.insertedId()));
    }

    @Transactional
    public Approval review(Actor actor, long id, Review request) {
        actor.require(APPROVAL_REVIEW);
        long tenant = actor.tenantId();
        Approval approval = requireApproval(approvals.lock(tenant, id));
        if (approval.requesterId() == actor.userId()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "申请人不能审批自己的申请");
        }
        if (approval.state() != State.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "该申请已处理");
        }
        tickets.finishApproval(actor, approval.ticketId(), request.approved());
        Instant now = Instant.now();
        State decision = request.approved() ? State.APPROVED : State.REJECTED;
        approvals.decide(tenant, id, actor.userId(), decision, request.opinion().strip(), now);
        if (decision == State.APPROVED) {
            executeSimulation(tenant, approval, now);
        }
        return requireApproval(approvals.detail(tenant, id));
    }

    private void executeSimulation(long tenant, Approval approval, Instant now) {
        OrderSnapshot order = approvals.lockOrder(tenant, approval.orderId());
        amount(approval.action(), approval.amountCents(), order.amountCents(), order.status());
        if (approvals.recordApprovedAction(tenant, approval.id(), now) != 1) {
            throw new IllegalStateException("缺少可执行的审批记录");
        }
        String next = switch (approval.action()) {
            case REFUND -> "REFUNDED";
            case CANCEL_ORDER -> "CANCELLED";
            case COMPENSATION -> null;
        };
        if (next != null && approvals.applyOrderChange(tenant, approval.id(), next, now) != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "订单状态已变化");
        }
        approvals.executed(tenant, approval.id(), "模拟动作已入账。执行凭证 #" + approval.id(), now);
    }

    static long amount(Action type, Long requested, long orderAmount, String status) {
        if (type == Action.COMPENSATION) {
            if (requested == null || requested < 1 || requested > orderAmount || status.equals("CANCELLED")) {
                throw new ApiException(HttpStatus.CONFLICT, "赔偿金额须大于零且不超过订单金额，订单须有效");
            }
            return requested;
        }
        if (!status.equals("PAID")) {
            throw new ApiException(HttpStatus.CONFLICT, "演示退订和全额退款仅适用于待发货订单");
        }
        long desired = type == Action.REFUND ? orderAmount : 0;
        if (requested != null && requested != desired) {
            throw new ApiException(HttpStatus.CONFLICT, "所申请金额与本操作允许的金额不符");
        }
        return desired;
    }

    private Approval requireApproval(Approval result) {
        if (result == null) throw new ApiException(HttpStatus.NOT_FOUND, "审批任务不存在");
        return result;
    }
}
