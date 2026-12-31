package com.helpflow.workflow;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

import static com.helpflow.workflow.ApprovalRecords.*;

@Mapper
public interface ApprovalMapper {
    String DETAILS = """
            SELECT a.id, a.ticket_id, a.order_id, o.order_number, a.action, a.amount_cents, a.state,
                   a.requester_id, ru.display_name AS requester_name, a.reviewer_id, rv.display_name AS reviewer_name,
                   a.reason, a.opinion, a.execution_result, a.created_at, a.reviewed_at, a.executed_at
              FROM ticket_approval a
              JOIN sys_user ru ON ru.tenant_id = a.tenant_id AND ru.id = a.requester_id
              LEFT JOIN sys_user rv ON rv.tenant_id = a.tenant_id AND rv.id = a.reviewer_id
              JOIN orders o ON o.tenant_id = a.tenant_id AND o.id = a.order_id
             WHERE a.tenant_id = #{tenantId}
            """;

    @Select(DETAILS + " AND a.id = #{id}")
    Approval detail(long tenantId, long id);

    @Select(DETAILS + " AND a.id = #{id} FOR UPDATE OF a")
    Approval lock(long tenantId, long id);

    @Select(DETAILS + """
             AND (#{state} IS NULL OR a.state = #{state})
             AND (#{reviewer} IS NULL OR a.requester_id <> #{reviewer})
             ORDER BY a.id DESC LIMIT #{size} OFFSET #{offset}
            """)
    List<Approval> queue(long tenantId, State state, Long reviewer, int size, long offset);

    @Select("""
            SELECT COUNT(*) FROM ticket_approval WHERE tenant_id = #{tenantId}
             AND (#{state} IS NULL OR state = #{state}) AND (#{reviewer} IS NULL OR requester_id <> #{reviewer})
            """)
    long count(long tenantId, State state, Long reviewer);

    @Select(DETAILS + " AND a.ticket_id = #{ticketId} ORDER BY a.id DESC LIMIT 50 OFFSET #{offset}")
    List<Approval> ticketHistory(long tenantId, long ticketId, long offset);

    @Insert("""
            INSERT INTO ticket_approval (tenant_id, ticket_id, order_id, requester_id, action, amount_cents, reason,
                                         state, created_at)
            VALUES (#{tenantId}, #{ticket}, #{order}, #{requester}, #{action}, #{amount}, #{reason}, 'PENDING', #{now})
            """)
    void submit(long tenantId, long ticket, long order, long requester, Action action, long amount, String reason, Instant now);

    @Select("SELECT LAST_INSERT_ID()")
    long insertedId();

    @Update("""
            UPDATE ticket_approval SET reviewer_id = #{reviewer}, state = #{state}, opinion = #{opinion}, reviewed_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id} AND state = 'PENDING'
            """)
    void decide(long tenantId, long id, long reviewer, State state, String opinion, Instant now);

    @Select("SELECT id, amount_cents, status FROM orders WHERE tenant_id = #{tenantId} AND id = #{id} FOR UPDATE")
    OrderSnapshot lockOrder(long tenantId, long id);

    @Insert("""
            INSERT INTO order_action_simulation (tenant_id, approval_id, order_id, action, amount_cents, created_at)
            SELECT tenant_id, id, order_id, action, amount_cents, #{now}
              FROM ticket_approval WHERE tenant_id = #{tenantId} AND id = #{id}
               AND state = 'APPROVED' AND reviewer_id IS NOT NULL AND executed_at IS NULL
            """)
    int recordApprovedAction(long tenantId, long id, Instant now);

    @Update("""
            UPDATE orders o JOIN order_action_simulation s ON s.tenant_id = o.tenant_id AND s.order_id = o.id
               SET o.status = #{next}, o.updated_at = #{now}
             WHERE s.tenant_id = #{tenantId} AND s.approval_id = #{approvalId} AND o.status = 'PAID'
            """)
    int applyOrderChange(long tenantId, long approvalId, String next, Instant now);

    @Update("""
            UPDATE ticket_approval SET execution_result = #{result}, executed_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id} AND state = 'APPROVED'
            """)
    void executed(long tenantId, long id, String result, Instant now);
}
