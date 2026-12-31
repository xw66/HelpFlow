package com.helpflow.notification;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

@Mapper
public interface OutboxMapper {
    String SELECT = "SELECT id, tenant_id, kind, entity_id, payload, attempts, handled_at FROM outbox_event ";

    @Insert("""
            INSERT INTO outbox_event (tenant_id, kind, entity_id, payload, created_at, available_at)
            VALUES (#{tenant}, #{kind}, #{entity}, #{payload}, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """)
    void enqueue(long tenant, String kind, long entity, String payload);

    @Select(SELECT + """
             WHERE handled_at IS NULL AND available_at <= UTC_TIMESTAMP(6)
               AND (published_at IS NULL OR published_at < UTC_TIMESTAMP(6) - INTERVAL 5 MINUTE)
             ORDER BY available_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
            """)
    Event next();

    @Select(SELECT + " WHERE id = #{id}")
    Event event(long id);

    @Select(SELECT + " WHERE id = #{id} FOR UPDATE")
    Event lock(long id);

    @Update("UPDATE outbox_event SET published_at = UTC_TIMESTAMP(6), attempts = attempts + 1 WHERE id = #{id}")
    void published(long id);

    @Update("UPDATE outbox_event SET available_at = #{available}, attempts = attempts + 1 WHERE id = #{id}")
    void defer(long id, Instant available);

    @Update("UPDATE outbox_event SET handled_at = UTC_TIMESTAMP(6) WHERE id = #{id} AND handled_at IS NULL")
    void handled(long id);

    record Event(long id, long tenantId, String kind, long entityId, String payload, int attempts, Instant handledAt) {}
}
