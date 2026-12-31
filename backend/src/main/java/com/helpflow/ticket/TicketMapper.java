package com.helpflow.ticket;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

import static com.helpflow.ticket.TicketRecords.*;

@Mapper
public interface TicketMapper {
    String COLUMNS = """
            SELECT t.id, t.customer_id, c.user_id AS customer_user_id, cu.display_name AS customer_name,
                   t.assignee_id, au.display_name AS assignee_name, t.subject, t.description, t.priority,
                   t.status, t.created_at, t.updated_at, t.sla_due_at, t.resolved_at, t.closed_at, t.archived_at,
                   t.taken_over_by, hu.display_name AS takeover_name, t.taken_over_at, o.order_number
            """;
    String JOINS = """
              FROM ticket t
              JOIN customer c ON c.tenant_id = t.tenant_id AND c.id = t.customer_id
              JOIN sys_user cu ON cu.tenant_id = c.tenant_id AND cu.id = c.user_id
              LEFT JOIN sys_user au ON au.tenant_id = t.tenant_id AND au.id = t.assignee_id
              LEFT JOIN sys_user hu ON hu.tenant_id = t.tenant_id AND hu.id = t.taken_over_by
              LEFT JOIN orders o ON o.tenant_id = t.tenant_id AND o.id = t.order_id
             WHERE t.tenant_id = #{scope.tenantId}
               AND (#{scope.customerUserId} IS NULL OR c.user_id = #{scope.customerUserId})
            """;
    String FILTER = """
              <choose>
                <when test="filter.archived">AND t.archived_at IS NOT NULL</when>
                <otherwise>AND t.archived_at IS NULL</otherwise>
              </choose>
              <if test="filter.status != null">AND t.status = #{filter.status}</if>
              <if test="filter.priority != null">AND t.priority = #{filter.priority}</if>
              <if test="filter.overdue">AND t.resolved_at IS NULL AND t.sla_due_at &lt; CURRENT_TIMESTAMP(6)</if>
              <if test="filter.q != null and filter.q != ''">
                AND (LOCATE(#{filter.q}, t.subject) > 0 OR CAST(t.id AS CHAR) = #{filter.q})
              </if>
            """;

    @Select("<script>" + COLUMNS + JOINS + FILTER + """
             ORDER BY t.id DESC LIMIT #{filter.limit} OFFSET #{filter.offset}
            </script>
            """)
    List<Ticket> list(Scope scope, Filter filter);

    @Select("<script>SELECT COUNT(*) " + JOINS + FILTER + "</script>")
    long count(Scope scope, Filter filter);

    @Select("""
            SELECT COUNT(*) AS total,
                   COUNT(CASE WHEN t.resolved_at IS NULL THEN 1 END) AS open,
                   COUNT(CASE WHEN t.resolved_at IS NULL AND t.sla_due_at < CURRENT_TIMESTAMP(6) THEN 1 END) AS overdue,
                   CAST(AVG(TIMESTAMPDIFF(SECOND, t.created_at, t.resolved_at)) AS SIGNED) AS average_resolution_seconds
            """ + JOINS + " AND t.archived_at IS NULL")
    Overview overview(@Param("scope") Scope scope);

    @Select("""
            SELECT t.id, t.subject, t.priority, t.status, t.sla_due_at FROM ticket t
              JOIN customer c ON c.tenant_id = t.tenant_id AND c.id = t.customer_id
             WHERE t.tenant_id = #{tenant} AND c.user_id = #{user} AND t.archived_at IS NULL AND t.status <> 'CLOSED'
             ORDER BY t.updated_at DESC, t.id DESC LIMIT 6
            """)
    List<WorkItem> customerWork(long tenant, long user);

    @Select("""
            SELECT id, subject, priority, status, sla_due_at FROM ticket
             WHERE tenant_id = #{tenant} AND assignee_id = #{user} AND archived_at IS NULL
               AND status NOT IN ('RESOLVED', 'CLOSED')
             ORDER BY sla_due_at, priority, id LIMIT 8
            """)
    List<WorkItem> assignedWork(long tenant, long user);

    @Select(COLUMNS + JOINS + " AND t.id = #{id}")
    Ticket get(Scope scope, long id);

    @Select("SELECT hu.display_name AS takeover_name, t.status, t.updated_at, c.user_id AS customer_user_id, o.order_number "
            + JOINS + " AND t.id = #{id}")
    Collaboration collaboration(Scope scope, long id);

    @Select(COLUMNS + JOINS + " AND t.id = #{id} FOR UPDATE OF t")
    Ticket lock(Scope scope, long id);

    @Select("""
            SELECT id FROM customer WHERE tenant_id = #{tenantId} AND user_id = #{userId}
            """)
    Long customerId(long tenantId, long userId);

    @Select("""
            SELECT c.id, c.user_id, u.display_name, u.username
              FROM customer c JOIN sys_user u ON u.tenant_id = c.tenant_id AND u.id = c.user_id
             WHERE c.tenant_id = #{tenantId} AND u.active = TRUE
               AND (u.id = #{includeUserId} OR LOCATE(#{q}, u.display_name) > 0
                    OR LOCATE(#{q}, u.username) > 0 OR #{q} = '')
             ORDER BY (u.id = #{includeUserId}) DESC, c.id LIMIT 50
            """)
    List<Customer> customers(long tenantId, String q, Long includeUserId);

    @Select("SELECT id FROM sys_tenant WHERE id = #{tenantId} FOR UPDATE")
    long lockTenant(long tenantId);

    @Select("""
            SELECT u.id, u.display_name, COUNT(t.id) AS open_count
              FROM sys_user u
              JOIN sys_user_role ur ON ur.tenant_id = u.tenant_id AND ur.user_id = u.id
              JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id
              JOIN sys_role_permission rp ON rp.tenant_id = ur.tenant_id AND rp.role_id = ur.role_id
              LEFT JOIN ticket t ON t.tenant_id = u.tenant_id AND t.assignee_id = u.id
                                AND t.archived_at IS NULL AND t.status NOT IN ('RESOLVED', 'CLOSED')
             WHERE u.tenant_id = #{tenantId} AND u.active = TRUE AND r.code = 'AGENT'
               AND rp.permission_code = 'TICKET_OPERATE' AND (#{assigneeId} IS NULL OR u.id = #{assigneeId})
               AND EXISTS (SELECT 1 FROM sys_role_permission visible
                            WHERE visible.tenant_id = ur.tenant_id AND visible.role_id = ur.role_id
                              AND visible.permission_code = 'TICKET_USE')
             GROUP BY u.id, u.display_name
             ORDER BY open_count, u.id LIMIT 100
            """)
    List<Candidate> candidates(long tenantId, Long assigneeId);

    @Insert("""
            INSERT INTO ticket (tenant_id, customer_id, created_by, subject, description, priority, status,
                                request_key, request_hash, created_at, updated_at, sla_due_at, order_id)
            VALUES (#{tenantId}, #{customerId}, #{creatorId}, #{subject}, #{description}, #{priority}, 'NEW',
                    #{key}, #{hash}, #{now}, #{now}, #{dueAt}, #{orderId})
            """)
    void insert(long tenantId, long customerId, long creatorId, String subject, String description,
                TicketPriority priority, String key, String hash, Instant now, Instant dueAt, Long orderId);

    @Select("""
            SELECT id, request_hash FROM ticket WHERE tenant_id = #{tenantId}
               AND created_by = #{creatorId} AND request_key = #{key} FOR UPDATE
            """)
    Creation creation(long tenantId, long creatorId, String key);

    @Update("""
            UPDATE ticket SET subject = #{subject}, description = #{description}, priority = #{priority},
                              sla_due_at = #{dueAt}, updated_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void edit(long tenantId, long id, String subject, String description, TicketPriority priority,
              Instant dueAt, Instant now);

    @Update("""
            UPDATE ticket SET assignee_id = #{assigneeId}, status = #{status}, updated_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void assign(long tenantId, long id, long assigneeId, TicketState status, Instant now);

    @Insert("""
            INSERT INTO ticket_assignment (tenant_id, ticket_id, actor_id, previous_assignee_id, assignee_id,
                                           automatic, created_at)
            VALUES (#{tenantId}, #{id}, #{actorId}, #{previous}, #{assigneeId}, #{automatic}, #{now})
            """)
    void addAssignment(long tenantId, long id, long actorId, Long previous, long assigneeId,
                       boolean automatic, Instant now);

    @Update("""
            UPDATE ticket SET status = #{status}, resolved_at = #{resolvedAt}, closed_at = #{closedAt}, updated_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void changeState(long tenantId, long id, TicketState status, Instant resolvedAt, Instant closedAt, Instant now);

    @Update("""
            UPDATE ticket SET archived_at = #{now}, updated_at = #{now} WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void archive(long tenantId, long id, Instant now);

    @Update("""
            UPDATE ticket SET taken_over_by = #{operator}, taken_over_at = #{claimedAt}, updated_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void takeover(long tenantId, long id, Long operator, Instant claimedAt, Instant now);

    @Insert("""
            INSERT INTO ticket_comment (tenant_id, ticket_id, author_id, content, created_at)
            VALUES (#{tenantId}, #{id}, #{actorId}, #{content}, #{now})
            """)
    void addComment(long tenantId, long id, long actorId, String content, Instant now);

    @Update("UPDATE ticket SET updated_at = #{now} WHERE tenant_id = #{tenantId} AND id = #{id}")
    void touch(long tenantId, long id, Instant now);

    @Select("SELECT LAST_INSERT_ID()")
    long insertedComment();

    @Insert("""
            INSERT INTO ticket_operation_log (tenant_id, ticket_id, actor_id, operation, from_status, to_status,
                                              detail, created_at)
            VALUES (#{tenantId}, #{id}, #{actorId}, #{operation}, #{from}, #{to}, #{detail}, #{now})
            """)
    void audit(long tenantId, long id, Long actorId, String operation, TicketState from, TicketState to,
               String detail, Instant now);

    @Select("""
            SELECT c.id, c.author_id, u.display_name AS author_name, c.content, c.created_at
              FROM ticket_comment c
              JOIN sys_user u ON u.tenant_id = c.tenant_id AND u.id = c.author_id
             WHERE c.tenant_id = #{tenantId} AND c.ticket_id = #{id}
             ORDER BY c.id DESC LIMIT 50 OFFSET #{offset}
            """)
    List<Comment> comments(long tenantId, long id, long offset);

    @Select("""
            SELECT o.id, o.actor_id, u.display_name AS actor_name, o.operation, o.from_status, o.to_status,
                   o.detail, o.created_at
              FROM ticket_operation_log o
              LEFT JOIN sys_user u ON u.tenant_id = o.tenant_id AND u.id = o.actor_id
             WHERE o.tenant_id = #{tenantId} AND o.ticket_id = #{id}
             ORDER BY o.id DESC LIMIT 50 OFFSET #{offset}
            """)
    List<Operation> operations(long tenantId, long id, long offset);

    @Select("""
            SELECT t.tenant_id, t.id, u.id AS assignee_id, t.subject, t.status
              FROM ticket t
              LEFT JOIN sys_user u ON u.tenant_id = t.tenant_id AND u.id = t.assignee_id AND u.active = TRUE
             WHERE t.sla_reminded_at IS NULL AND t.sla_due_at < #{now} AND t.resolved_at IS NULL
             ORDER BY t.sla_due_at, t.id LIMIT 50 FOR UPDATE OF t SKIP LOCKED
            """)
    List<Due> lockOverdue(Instant now);

    @Update("UPDATE ticket SET sla_reminded_at = #{now} WHERE tenant_id = #{tenantId} AND id = #{id}")
    void markReminded(long tenantId, long id, Instant now);
}
