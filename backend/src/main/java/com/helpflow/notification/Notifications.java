package com.helpflow.notification;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

@Mapper
public interface Notifications {
    @Insert("""
            INSERT INTO notification_record (tenant_id, user_id, ticket_id, kind, content, created_at)
            VALUES (#{tenantId}, #{userId}, #{ticketId}, #{kind}, #{content}, #{now})
            """)
    void add(long tenantId, long userId, Long ticketId, String kind, String content, Instant now);

    @Insert("""
            INSERT INTO notification_record (tenant_id, user_id, ticket_id, kind, content, created_at)
            SELECT u.tenant_id, u.id, #{ticketId}, #{kind}, #{content}, #{now}
              FROM sys_user u
              JOIN sys_user_role ur ON ur.tenant_id = u.tenant_id AND ur.user_id = u.id
              JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id
             WHERE u.tenant_id = #{tenantId} AND u.active = TRUE AND r.code = 'TENANT_ADMIN'
            """)
    void addForAdministrators(long tenantId, long ticketId, String kind, String content, Instant now);

    @Select("""
            SELECT id, ticket_id, kind, content, created_at FROM notification_record
             WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL
             ORDER BY id DESC LIMIT 30
            """)
    List<Notice> inbox(long tenantId, long userId);

    @Select("SELECT COUNT(*) FROM notification_record WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL")
    long unreadCount(long tenantId, long userId);

    @Update("""
            UPDATE notification_record SET read_at = CURRENT_TIMESTAMP(6)
             WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND id = #{id} AND read_at IS NULL
            """)
    void read(long tenantId, long userId, long id);

    @Update("""
            UPDATE notification_record SET read_at = CURRENT_TIMESTAMP(6)
             WHERE tenant_id = #{tenantId} AND user_id = #{userId} AND read_at IS NULL
            """)
    void readAll(long tenantId, long userId);

    record Notice(long id, Long ticketId, String kind, String content, Instant createdAt) {}
}
