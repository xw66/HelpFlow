package com.helpflow.ai;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

import static com.helpflow.ai.ConversationRecords.*;

@Mapper
public interface ConversationMapper {
    String CONVERSATION = """
            SELECT id, linked_ticket_id, title, summary, summarized_through, active_turn, turn_started_at,
                   created_at, updated_at FROM ai_conversation
             WHERE tenant_id = #{tenant} AND user_id = #{owner} AND deleted_at IS NULL
            """;
    String ENTRY = """
            SELECT id, role, content, run_id, model_mode, status, created_ticket_id, sources,
                   elapsed_ms, prompt_tokens, completion_tokens, resolved, created_at, pending_action
              FROM ai_message WHERE tenant_id = #{tenant} AND conversation_id = #{id}
            """;

    @Select(CONVERSATION + " ORDER BY updated_at DESC, id DESC LIMIT 25 OFFSET #{offset}")
    List<Conversation> list(long tenant, long owner, long offset);

    @Select("SELECT COUNT(*) FROM ai_conversation WHERE tenant_id = #{tenant} AND user_id = #{owner} AND deleted_at IS NULL")
    long count(long tenant, long owner);

    @Select(CONVERSATION + " AND id = #{id}")
    Conversation owned(long tenant, long owner, long id);

    @Select(CONVERSATION + " AND id = #{id} FOR UPDATE")
    Conversation lock(long tenant, long owner, long id);

    @Select("SELECT id FROM sys_user WHERE tenant_id = #{tenant} AND id = #{owner} FOR UPDATE")
    long lockOwner(long tenant, long owner);

    @Select(CONVERSATION + " AND linked_ticket_id = #{ticket} ORDER BY updated_at DESC, id DESC LIMIT 1 FOR UPDATE")
    Conversation linked(long tenant, long owner, long ticket);

    @Select(CONVERSATION + """
             AND id = (SELECT conversation_id FROM ai_message WHERE tenant_id = #{tenant} AND id = #{message})
             FOR UPDATE
            """)
    Conversation lockForMessage(long tenant, long owner, long message);

    @Update("""
            UPDATE ai_conversation SET linked_ticket_id = COALESCE(linked_ticket_id, #{ticket}), updated_at = #{now}
             WHERE tenant_id = #{tenant} AND user_id = #{owner} AND id = #{id}
            """)
    void link(long tenant, long owner, long id, long ticket, Instant now);

    @Update("""
            UPDATE ai_message SET pending_action = #{action}
             WHERE tenant_id = #{tenant} AND conversation_id = #{id} AND id = #{message} AND role = 'ASSISTANT'
            """)
    void action(long tenant, long id, long message, String action);

    @Insert("""
            INSERT INTO ai_conversation (tenant_id, user_id, linked_ticket_id, title, created_at, updated_at)
            VALUES (#{tenant}, #{owner}, #{ticket}, '新会话', #{now}, #{now})
            """)
    void create(long tenant, long owner, Long ticket, Instant now);

    @Select("SELECT LAST_INSERT_ID()")
    long insertedId();

    @Update("""
            UPDATE ai_conversation SET active_turn = #{turn}, turn_started_at = #{now}, updated_at = #{now},
                                       title = #{title}, summary = #{summary}, summarized_through = #{through}
             WHERE tenant_id = #{tenant} AND user_id = #{owner} AND id = #{id}
            """)
    void begin(long tenant, long owner, long id, String turn, String title, String summary, long through, Instant now);

    @Update("""
            UPDATE ai_conversation SET active_turn = NULL, turn_started_at = NULL, updated_at = #{now},
                                       linked_ticket_id = COALESCE(linked_ticket_id, #{newTicket})
             WHERE tenant_id = #{tenant} AND user_id = #{owner} AND id = #{id}
            """)
    void end(long tenant, long owner, long id, Long newTicket, Instant now);

    @Update("""
            UPDATE ai_conversation SET deleted_at = #{now} WHERE tenant_id = #{tenant} AND user_id = #{owner} AND id = #{id}
            """)
    void delete(long tenant, long owner, long id, Instant now);

    @Select(ENTRY + " AND (#{before} IS NULL OR id < #{before}) ORDER BY id DESC LIMIT #{size}")
    List<Entry> entries(long tenant, long id, int size, Long before);

    @Select(ENTRY + " AND id > #{after} AND id < #{before} ORDER BY id DESC LIMIT 40")
    List<Entry> older(long tenant, long id, long after, long before);

    @Select(ENTRY + " AND id = #{entryId}")
    Entry entry(long tenant, long id, long entryId);

    @Select(ENTRY + " AND id = #{entryId} FOR UPDATE")
    Entry lockEntry(long tenant, long id, long entryId);

    @Insert("INSERT INTO ai_message (tenant_id, conversation_id, role, content, created_at) VALUES (#{tenant}, #{id}, 'USER', #{content}, #{now})")
    void question(long tenant, long id, String content, Instant now);

    @Insert("""
            INSERT INTO ai_message (tenant_id, conversation_id, role, content, run_id, model_mode, status,
                                    created_ticket_id, sources, elapsed_ms, prompt_tokens, completion_tokens, created_at, pending_action)
            VALUES (#{tenant}, #{id}, 'ASSISTANT', #{content}, #{run}, #{mode}, #{status},
                    #{ticket}, #{sources}, #{elapsed}, #{prompt}, #{completion}, #{now}, #{action})
            """)
    void answer(long tenant, long id, String content, String run, String mode, String status, Long ticket,
                String sources, long elapsed, Integer prompt, Integer completion, Instant now, String action);

    @Update("""
            UPDATE ai_message SET resolved = #{resolved}
             WHERE tenant_id = #{tenant} AND conversation_id = #{id} AND id = #{message} AND role = 'ASSISTANT'
              AND status = 'COMPLETED'
            """)
    int feedback(long tenant, long id, long message, boolean resolved);
}
