package com.helpflow.evaluation;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;

@Mapper
public interface EvaluationMapper {
    @Insert("""
            INSERT INTO ai_evaluation_record (tenant_id, created_by, model_mode, dataset_version, rag_cases, agent_cases, metrics)
            VALUES (#{tenant}, #{actor}, #{mode}, #{dataset}, #{rag}, #{agent}, #{metrics})
            """)
    void save(long tenant, long actor, String mode, String dataset, int rag, int agent, String metrics);

    @Select("SELECT LAST_INSERT_ID()")
    long insertedId();

    @Select("""
            SELECT id, model_mode, dataset_version, rag_cases, agent_cases, metrics, created_at
              FROM ai_evaluation_record WHERE tenant_id = #{tenant}
             ORDER BY id DESC LIMIT 20 OFFSET #{offset}
            """)
    List<Result> list(long tenant, long offset);

    record Result(long id, String modelMode, String datasetVersion, int ragCases, int agentCases, String metrics,
                  Instant createdAt) {}
}
