package com.helpflow.ticket;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;

@Mapper
public interface TicketAdviceMapper {
    @Select("SELECT subject, description FROM ticket WHERE tenant_id = #{tenant} AND id = #{ticket}")
    Input input(long tenant, long ticket);

    @Select("""
            SELECT a.status, a.model_mode, a.category, a.summary, a.recommended_priority, a.department,
                   a.assignee_id, u.display_name AS assignee_name, a.fields, a.created_at
              FROM ticket_ai_advice a LEFT JOIN sys_user u ON u.tenant_id = a.tenant_id AND u.id = a.assignee_id
             WHERE a.tenant_id = #{tenant} AND a.ticket_id = #{ticket}
            """)
    Advice get(long tenant, long ticket);

    @Insert("""
            INSERT INTO ticket_ai_advice (tenant_id, ticket_id, model_mode, status, category, summary,
                                          recommended_priority, department, assignee_id, fields, created_at)
            VALUES (#{tenant}, #{ticket}, #{mode}, #{status}, #{category}, #{summary}, #{priority},
                    #{department}, #{assignee}, #{fields}, UTC_TIMESTAMP(6))
            ON DUPLICATE KEY UPDATE ticket_id = ticket_id
            """)
    void save(long tenant, long ticket, String mode, String status, String category, String summary,
              TicketPriority priority, String department, Long assignee, String fields);

    record Input(String subject, String description) {}

    record Advice(String status, String modelMode, String category, String summary, TicketPriority recommendedPriority,
                  String department, Long assigneeId, String assigneeName, String fields, Instant createdAt) {}
}
