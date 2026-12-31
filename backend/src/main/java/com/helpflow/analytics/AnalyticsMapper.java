package com.helpflow.analytics;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;

@Mapper
public interface AnalyticsMapper {
    @Select("""
            SELECT COUNT(*) AS total, COUNT(CASE WHEN created_at >= #{today} AND created_at < #{tomorrow} THEN 1 END) AS today,
                   COUNT(CASE WHEN resolved_at IS NULL THEN 1 END) AS open,
                   COUNT(CASE WHEN resolved_at IS NOT NULL THEN 1 END) AS resolved,
                   CAST(AVG(TIMESTAMPDIFF(SECOND, created_at, resolved_at)) AS SIGNED) AS average_resolution_seconds,
                   COUNT(CASE WHEN resolved_at IS NULL AND sla_due_at < UTC_TIMESTAMP(6) THEN 1 END) AS overdue
              FROM ticket WHERE tenant_id = #{tenant} AND created_at >= #{since} AND created_at < #{tomorrow}
            """)
    TicketStats tickets(long tenant, Instant since, Instant today, Instant tomorrow);

    @Select("""
            SELECT COUNT(*) AS answers, COUNT(CASE WHEN JSON_LENGTH(m.sources) > 0 THEN 1 END) AS knowledge_hits,
                   COUNT(CASE WHEN m.created_ticket_id IS NOT NULL THEN 1 END) AS ai_tickets,
                   COUNT(CASE WHEN m.resolved = TRUE AND m.status = 'COMPLETED' AND c.linked_ticket_id IS NULL
                              AND m.created_ticket_id IS NULL THEN 1 END) AS automatic_resolutions,
                   (SELECT COUNT(*) FROM ticket_ai_advice a WHERE a.tenant_id = #{tenant}
                     AND a.model_mode = #{mode} AND a.status = 'COMPLETED'
                     AND a.created_at >= #{since} AND a.created_at < #{until}) AS advised_tickets
              FROM ai_message m JOIN ai_conversation c ON c.tenant_id = m.tenant_id AND c.id = m.conversation_id
              WHERE m.tenant_id = #{tenant} AND m.role = 'ASSISTANT' AND m.model_mode = #{mode}
                AND m.created_at >= #{since} AND m.created_at < #{until}
            """)
    AiStats ai(long tenant, String mode, Instant since, Instant until);

    @Select("""
            SELECT MIN(subject) AS label, COUNT(*) AS volume FROM ticket
             WHERE tenant_id = #{tenant} AND created_at >= #{since} AND created_at < #{until}
             GROUP BY LOWER(TRIM(subject)) ORDER BY volume DESC, label LIMIT 10
            """)
    List<Rank> questions(long tenant, Instant since, Instant until);

    @Select("""
            SELECT u.display_name AS label, COUNT(*) AS volume FROM ticket t
              JOIN sys_user u ON u.tenant_id = t.tenant_id AND u.id = t.assignee_id
             WHERE t.tenant_id = #{tenant} AND t.created_at >= #{since} AND t.created_at < #{until}
             GROUP BY u.id, u.display_name ORDER BY volume DESC, u.id LIMIT 10
            """)
    List<Rank> workload(long tenant, Instant since, Instant until);

    @Select("""
            SELECT DATE_FORMAT(CONVERT_TZ(created_at, '+00:00', '+08:00'), #{format}) AS label, COUNT(*) AS volume
              FROM ticket WHERE tenant_id = #{tenant} AND created_at >= #{since} AND created_at < #{until}
             GROUP BY label ORDER BY label
            """)
    List<Rank> trend(long tenant, Instant since, Instant until, String format);

    @Select("""
            SELECT AVG(stars) AS average, COUNT(*) AS responses FROM ticket_rating
             WHERE tenant_id = #{tenant} AND created_at >= #{since} AND created_at < #{until}
            """)
    Satisfaction satisfaction(long tenant, Instant since, Instant until);

    @Select("""
            SELECT CAST(AVG(TIMESTAMPDIFF(SECOND, t.created_at,
                       (SELECT MIN(r.created_at) FROM ticket_comment r
                         WHERE r.tenant_id = t.tenant_id AND r.ticket_id = t.id
                           AND r.author_id <> c.user_id AND r.created_at < #{until}))) AS SIGNED)
              FROM ticket t JOIN customer c ON c.tenant_id = t.tenant_id AND c.id = t.customer_id
             WHERE t.tenant_id = #{tenant} AND t.created_at >= #{since} AND t.created_at < #{until}
            """)
    Long firstResponse(long tenant, Instant since, Instant until);

    @Select("""
            SELECT MIN(LEFT(REGEXP_REPLACE(TRIM(q.content), '[[:space:]]+', ' '), 160)) AS label, COUNT(*) AS volume
              FROM ai_message a JOIN ai_conversation c ON c.tenant_id = a.tenant_id AND c.id = a.conversation_id
              JOIN ai_message q ON q.tenant_id = a.tenant_id AND q.id = (
                  SELECT u.id FROM ai_message u WHERE u.tenant_id = a.tenant_id AND u.conversation_id = c.id
                    AND u.id < a.id AND u.role = 'USER' ORDER BY u.id DESC LIMIT 1)
             WHERE a.tenant_id = #{tenant} AND a.role = 'ASSISTANT' AND a.model_mode = #{mode}
               AND a.created_at >= #{since} AND a.created_at < #{until} AND a.status = 'COMPLETED'
               AND (a.resolved = FALSE OR COALESCE(JSON_LENGTH(a.sources), 0) = 0) AND c.deleted_at IS NULL
               AND EXISTS (SELECT 1 FROM sys_user_role ur
                             JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id
                            WHERE ur.tenant_id = c.tenant_id AND ur.user_id = c.user_id AND r.code = 'CUSTOMER')
             GROUP BY LOWER(LEFT(REGEXP_REPLACE(TRIM(q.content), '[[:space:]]+', ' '), 160))
             ORDER BY volume DESC, label LIMIT 10
            """)
    List<Rank> blindSpots(long tenant, String mode, Instant since, Instant until);

    record TicketStats(long total, long today, long open, long resolved, Long averageResolutionSeconds, long overdue) {}
    record AiStats(long answers, long knowledgeHits, long aiTickets, long automaticResolutions, long advisedTickets) {}
    record Rank(String label, long volume) {}
    record Satisfaction(Double average, long responses) {}
}
