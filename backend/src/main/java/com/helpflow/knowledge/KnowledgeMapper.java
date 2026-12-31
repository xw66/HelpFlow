package com.helpflow.knowledge;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

import static com.helpflow.knowledge.KnowledgeRecords.*;

@Mapper
public interface KnowledgeMapper {
    String CUSTOMER_LIBRARY = """
              FROM knowledge_document d
              JOIN knowledge_document_version v ON v.tenant_id = d.tenant_id AND v.document_id = d.id
                                               AND v.revision = d.published_revision
             WHERE d.tenant_id = #{tenant} AND d.deleted_at IS NULL AND d.visibility = 'CUSTOMER'
               AND v.status = 'COMPLETED'
            """;
    String GUIDE_COLUMNS = """
            SELECT d.id, v.name, v.revision, v.chunk_count, v.created_at,
                    (SELECT LEFT(k.content, 220) FROM knowledge_chunk k
                      WHERE k.tenant_id = d.tenant_id AND k.version_id = v.id ORDER BY k.ordinal LIMIT 1) AS excerpt
            """;
    String GUIDE_SEARCH = """
               AND (#{keyword} = '' OR LOCATE(#{keyword}, v.name) > 0 OR EXISTS (
                   SELECT 1 FROM knowledge_chunk k
                    WHERE k.tenant_id = d.tenant_id AND k.version_id = v.id
                      AND (LOCATE(#{keyword}, k.location) > 0 OR LOCATE(#{keyword}, k.content) > 0)))
            """;

    @Select(GUIDE_COLUMNS + CUSTOMER_LIBRARY + GUIDE_SEARCH + " ORDER BY d.id DESC LIMIT 20 OFFSET #{offset}")
    List<Guide> guides(long tenant, String keyword, long offset);

    @Select("SELECT COUNT(*) " + CUSTOMER_LIBRARY + GUIDE_SEARCH)
    long guideCount(long tenant, String keyword);

    @Select(GUIDE_COLUMNS + CUSTOMER_LIBRARY + " AND d.id = #{id}")
    Guide guide(long tenant, long id);

    @Select("""
            SELECT k.ordinal, k.location, k.content
              FROM knowledge_chunk k JOIN knowledge_document_version v
                ON v.tenant_id = k.tenant_id AND v.id = k.version_id
              JOIN knowledge_document d ON d.tenant_id = v.tenant_id AND d.id = v.document_id AND d.published_revision = v.revision
             WHERE k.tenant_id = #{tenant} AND d.id = #{id} AND v.revision = #{revision}
               AND d.visibility = 'CUSTOMER' AND d.deleted_at IS NULL AND v.status = 'COMPLETED'
             ORDER BY k.ordinal LIMIT 12 OFFSET #{offset}
            """)
    List<GuideSection> guideSections(long tenant, long id, int revision, long offset);

    record Guide(long id, String name, int revision, int chunkCount, Instant createdAt, String excerpt) {}
    record GuideSection(int ordinal, String location, String content) {}
    String DOCUMENT = """
            SELECT d.id, d.name, d.visibility, d.latest_revision, d.published_revision, v.status, v.chunk_count,
                   v.error_message, d.created_at, d.updated_at
              FROM knowledge_document d
              JOIN knowledge_document_version v ON v.tenant_id = d.tenant_id AND v.document_id = d.id
                                               AND v.revision = d.latest_revision
             WHERE d.tenant_id = #{tenantId} AND d.deleted_at IS NULL
            """;

    @Select(DOCUMENT + " AND (#{status} IS NULL OR v.status = #{status}) ORDER BY d.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Document> documents(long tenantId, Status status, int size, long offset);

    @Select("""
            SELECT COUNT(*) FROM knowledge_document d
              JOIN knowledge_document_version v ON v.tenant_id = d.tenant_id AND v.document_id = d.id
                                               AND v.revision = d.latest_revision
             WHERE d.tenant_id = #{tenantId} AND d.deleted_at IS NULL AND (#{status} IS NULL OR v.status = #{status})
            """)
    long documentCount(long tenantId, Status status);

    @Select(DOCUMENT + " AND d.id = #{id}")
    Document document(long tenantId, long id);

    @Select(DOCUMENT + " AND d.id = #{id} FOR UPDATE OF d")
    Document lockDocument(long tenantId, long id);

    @Select("""
            SELECT id, revision, status, chunk_count, error_message, created_at
              FROM knowledge_document_version WHERE tenant_id = #{tenantId} AND document_id = #{documentId}
             ORDER BY revision DESC LIMIT #{size} OFFSET #{offset}
            """)
    List<Version> versions(long tenantId, long documentId, int size, long offset);

    @Insert("""
            INSERT INTO knowledge_document (tenant_id, created_by, name, visibility, latest_revision, created_at, updated_at)
            VALUES (#{tenantId}, #{creator}, #{name}, #{visibility}, 1, #{now}, #{now})
            """)
    void addDocument(long tenantId, long creator, String name, Visibility visibility, Instant now);

    @Select("SELECT LAST_INSERT_ID()")
    long lastInsertId();

    @Insert("""
            INSERT INTO knowledge_document_version (tenant_id, document_id, revision, name, content, status, created_at)
            VALUES (#{tenantId}, #{id}, #{revision}, #{name}, #{content}, 'PENDING', #{now})
            """)
    void addVersion(long tenantId, long id, int revision, String name, byte[] content, Instant now);

    @Insert("""
            INSERT INTO knowledge_document_version (tenant_id, document_id, revision, name, content, status, created_at)
            SELECT tenant_id, document_id, #{revision}, name, content, 'PENDING', #{now}
              FROM knowledge_document_version WHERE tenant_id = #{tenantId} AND document_id = #{id} AND revision = #{previous}
            """)
    void copyVersion(long tenantId, long id, int previous, int revision, Instant now);

    @Update("""
            UPDATE knowledge_document SET latest_revision = #{revision}, name = #{name}, updated_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void advance(long tenantId, long id, int revision, String name, Instant now);

    @Update("""
            UPDATE knowledge_document SET deleted_at = #{now}, updated_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void deleteDocument(long tenantId, long id, Instant now);

    @Update("""
            UPDATE knowledge_document_version SET status = 'PENDING', error_message = NULL,
                                                  processing_started_at = NULL, processing_token = NULL
             WHERE tenant_id = #{tenantId} AND document_id = #{id} AND revision = #{revision}
            """)
    void retry(long tenantId, long id, int revision);

    @Select("""
            SELECT v.status, v.processing_started_at FROM knowledge_document_version v
              JOIN knowledge_document d ON d.tenant_id = v.tenant_id AND d.id = v.document_id
                                        AND d.latest_revision = v.revision
             WHERE d.deleted_at IS NULL AND v.tenant_id = #{tenantId} AND v.id = #{id}
             FOR UPDATE OF v
            """)
    Work lockWork(long tenantId, long id);

    @Select("""
            SELECT id FROM knowledge_document_version
             WHERE tenant_id = #{tenantId} AND document_id = #{id} AND revision = #{revision}
            """)
    long versionId(long tenantId, long id, int revision);

    @Update("""
            UPDATE knowledge_document_version SET status = 'PROCESSING', processing_token = #{token},
                                                  processing_started_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void begin(long tenantId, long id, String token, Instant now);

    @Update("""
            UPDATE knowledge_document_version SET processing_started_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id} AND processing_token = #{token} AND status = 'PROCESSING'
            """)
    int renew(long tenantId, long id, String token, Instant now);

    @Select("""
            SELECT id, tenant_id, document_id, revision, name, content, processing_token
              FROM knowledge_document_version WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    Job job(long tenantId, long id);

    @Select("""
            SELECT id FROM knowledge_document_version
             WHERE tenant_id = #{tenantId} AND id = #{id} AND processing_token = #{token} AND status = 'PROCESSING'
             FOR UPDATE
            """)
    Long lockJob(long tenantId, long id, String token);

    @Insert("""
            <script>
            INSERT INTO knowledge_chunk (tenant_id, version_id, ordinal, location, content) VALUES
            <foreach collection="chunks" item="chunk" separator=",">
                (#{tenantId}, #{versionId}, #{chunk.ordinal}, #{chunk.location}, #{chunk.text})
            </foreach>
            </script>
            """)
    void addChunks(long tenantId, long versionId, List<Chunk> chunks);

    @Update("""
            UPDATE knowledge_document_version SET status = 'COMPLETED', chunk_count = #{chunks},
                                                  embedding_profile = #{profile}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void complete(long tenantId, long id, int chunks, String profile);

    @Update("""
            UPDATE knowledge_document SET published_revision = #{revision}, updated_at = #{now}
             WHERE tenant_id = #{tenantId} AND id = #{id}
            """)
    void publish(long tenantId, long id, int revision, Instant now);

    @Update("""
            UPDATE knowledge_document_version SET status = 'FAILED', error_message = #{message}
             WHERE tenant_id = #{tenantId} AND id = #{id} AND processing_token = #{token} AND status = 'PROCESSING'
            """)
    void fail(long tenantId, long id, String token, String message);

    @Select("""
            SELECT v.processing_token FROM knowledge_document d
              JOIN knowledge_document_version v ON v.tenant_id = d.tenant_id AND v.document_id = d.id
                                               AND v.revision = d.published_revision
             WHERE d.tenant_id = #{tenantId} AND d.deleted_at IS NULL AND v.status = 'COMPLETED'
               AND v.embedding_profile = #{profile} AND (#{customer} = FALSE OR d.visibility = 'CUSTOMER')
            """)
    List<String> publishedTokens(long tenantId, boolean customer, String profile);

    record Work(Status status, Instant processingStartedAt) {}
}
