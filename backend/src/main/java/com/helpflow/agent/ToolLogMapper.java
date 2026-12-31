package com.helpflow.agent;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

@Mapper
public interface ToolLogMapper {
    @Insert("""
            INSERT INTO ai_tool_call_log (tenant_id, user_id, run_id, sequence_number, tool_name,
                                         arguments, status, result_summary, duration_ms, created_at)
            VALUES (#{tenantId}, #{userId}, #{runId}, #{ordinal}, #{tool}, #{arguments},
                    'RUNNING', '{}', 0, UTC_TIMESTAMP(6))
            """)
    void begin(long tenantId, long userId, String runId, int ordinal, String tool, String arguments);

    @Update("""
            UPDATE ai_tool_call_log SET status = #{status}, result_summary = #{summary}, duration_ms = #{durationMs}
             WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND run_id = #{runId} AND sequence_number = #{ordinal}
            """)
    void finish(long tenantId, long userId, String runId, int ordinal, String status, String summary, long durationMs);

    @Select("""
            SELECT sequence_number AS ordinal, tool_name AS tool, arguments, status, result_summary, duration_ms, created_at
              FROM ai_tool_call_log WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND run_id = #{runId}
             ORDER BY sequence_number
            """)
    List<Trace> traces(long tenantId, long userId, String runId);

    record Trace(int ordinal, String tool, String arguments, String status, String resultSummary, long durationMs,
                 Instant createdAt) {}
}
