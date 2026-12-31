package com.helpflow.ticket;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;

import static com.helpflow.ticket.TicketRecords.*;

@Mapper
public interface TicketEvidenceMapper {
    @Insert("""
            INSERT INTO ticket_attachment (tenant_id, ticket_id, comment_id, name, media_type, size_bytes, content)
            VALUES (#{tenant}, #{ticket}, #{comment}, #{name}, #{mediaType}, #{size}, #{content})
            """)
    void add(long tenant, long ticket, Long comment, String name, String mediaType, int size, byte[] content);

    @Select("""
            <script>
            SELECT id, comment_id, name, media_type, size_bytes FROM ticket_attachment
             WHERE tenant_id = #{tenant} AND ticket_id = #{ticket} AND
               (comment_id IS NULL
               <if test="!comments.isEmpty()">
                 OR comment_id IN
                 <foreach collection="comments" item="comment" open="(" separator="," close=")">#{comment.id}</foreach>
               </if>
               )
             ORDER BY id
            </script>
            """)
    List<Attachment> list(long tenant, long ticket, List<Comment> comments);

    @Select("""
            SELECT name, media_type, content FROM ticket_attachment
             WHERE tenant_id = #{tenant} AND ticket_id = #{ticket} AND id = #{id}
            """)
    Binary download(long tenant, long ticket, long id);

    @Select("SELECT stars, feedback, created_at FROM ticket_rating WHERE tenant_id = #{tenant} AND ticket_id = #{ticket}")
    Rating rating(long tenant, long ticket);

    @Insert("""
            INSERT INTO ticket_rating (tenant_id, ticket_id, author_id, stars, feedback, created_at)
            VALUES (#{tenant}, #{ticket}, #{user}, #{stars}, #{feedback}, #{now})
            """)
    void rate(long tenant, long ticket, long user, int stars, String feedback, Instant now);

    record Binary(String name, String mediaType, byte[] content) {}
}
