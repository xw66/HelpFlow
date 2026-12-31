package com.helpflow.knowledge;

import com.helpflow.auth.Actor;
import com.helpflow.common.ApiException;
import com.helpflow.notification.Outbox;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.helpflow.knowledge.KnowledgeRecords.*;
import static com.helpflow.user.Permission.KNOWLEDGE_MANAGE;

@Service
public class KnowledgeDocuments {
    private static final Set<String> FORMATS = Set.of("pdf", "docx", "md", "txt");
    private final KnowledgeMapper documents;
    private final Outbox events;

    KnowledgeDocuments(KnowledgeMapper documents, Outbox events) {
        this.documents = documents;
        this.events = events;
    }

    DocumentPage list(Actor actor, Status status, int page, int size) {
        actor.require(KNOWLEDGE_MANAGE);
        long tenantId = actor.tenantId();
        return new DocumentPage(documents.documents(tenantId, status, size, ((long) page - 1) * size),
                documents.documentCount(tenantId, status), page, size);
    }

    public long failedCount(Actor actor) {
        actor.require(KNOWLEDGE_MANAGE);
        return documents.documentCount(actor.tenantId(), Status.FAILED);
    }

    DocumentDetail detail(Actor actor, long id, int page) {
        actor.require(KNOWLEDGE_MANAGE);
        Document document = requireDocument(documents.document(actor.tenantId(), id));
        return new DocumentDetail(document, documents.versions(actor.tenantId(), id, 20, ((long) page - 1) * 20));
    }

    @Transactional
    public Document upload(Actor actor, MultipartFile file, Visibility visibility) throws IOException {
        actor.require(KNOWLEDGE_MANAGE);
        String name = fileName(file);
        byte[] content = file.getBytes();
        Instant now = Instant.now();
        documents.addDocument(actor.tenantId(), actor.userId(), name, visibility, now);
        long id = documents.lastInsertId();
        documents.addVersion(actor.tenantId(), id, 1, name, content, now);
        events.index(actor.tenantId(), documents.lastInsertId());
        return requireDocument(documents.document(actor.tenantId(), id));
    }

    @Transactional
    public Document replace(Actor actor, long id, MultipartFile file) throws IOException {
        actor.require(KNOWLEDGE_MANAGE);
        String name = fileName(file);
        byte[] content = file.getBytes();
        long tenant = actor.tenantId();
        Document previous = idleDocument(documents.lockDocument(tenant, id));
        int revision = previous.latestRevision() + 1;
        Instant now = Instant.now();
        documents.addVersion(tenant, id, revision, name, content, now);
        events.index(tenant, documents.lastInsertId());
        documents.advance(tenant, id, revision, name, now);
        return requireDocument(documents.document(tenant, id));
    }

    @Transactional
    public Document reindex(Actor actor, long id) {
        actor.require(KNOWLEDGE_MANAGE);
        long tenant = actor.tenantId();
        Document previous = idleDocument(documents.lockDocument(tenant, id));
        int revision = previous.latestRevision() + 1;
        Instant now = Instant.now();
        documents.copyVersion(tenant, id, previous.latestRevision(), revision, now);
        events.index(tenant, documents.lastInsertId());
        documents.advance(tenant, id, revision, previous.name(), now);
        return requireDocument(documents.document(tenant, id));
    }

    @Transactional
    public void retry(Actor actor, long id) {
        actor.require(KNOWLEDGE_MANAGE);
        Document document = requireDocument(documents.lockDocument(actor.tenantId(), id));
        if (document.status() != Status.FAILED) {
            throw new ApiException(HttpStatus.CONFLICT, "仅可重试处理失败的版本");
        }
        documents.retry(actor.tenantId(), id, document.latestRevision());
        events.index(actor.tenantId(), documents.versionId(actor.tenantId(), id, document.latestRevision()));
    }

    @Transactional
    public void delete(Actor actor, long id) {
        actor.require(KNOWLEDGE_MANAGE);
        requireDocument(documents.lockDocument(actor.tenantId(), id));
        documents.deleteDocument(actor.tenantId(), id, Instant.now());
    }

    @Transactional
    public JobClaim claim(long tenant, long id) {
        Instant now = Instant.now();
        var work = documents.lockWork(tenant, id);
        if (work == null || work.status() == Status.COMPLETED || work.status() == Status.FAILED) {
            return new JobClaim(null, false);
        }
        if (work.status() == Status.PROCESSING && work.processingStartedAt().isAfter(now.minus(10, ChronoUnit.MINUTES))) {
            return new JobClaim(null, true);
        }
        documents.begin(tenant, id, UUID.randomUUID().toString(), now);
        return new JobClaim(documents.job(tenant, id), false);
    }

    boolean renew(Job job) {
        return documents.renew(job.tenantId(), job.id(), job.processingToken(), Instant.now()) == 1;
    }

    @Transactional
    public void publish(Job job, List<Chunk> chunks, String profile) {
        Document document = documents.lockDocument(job.tenantId(), job.documentId());
        if (document == null || document.latestRevision() != job.revision()) return;
        if (documents.lockJob(job.tenantId(), job.id(), job.processingToken()) == null) return;
        for (int offset = 0; offset < chunks.size(); offset += 100) {
            documents.addChunks(job.tenantId(), job.id(), chunks.subList(offset, Math.min(offset + 100, chunks.size())));
        }
        documents.complete(job.tenantId(), job.id(), chunks.size(), profile);
        documents.publish(job.tenantId(), job.documentId(), job.revision(), Instant.now());
    }

    void fail(Job job, String message) {
        documents.fail(job.tenantId(), job.id(), job.processingToken(), message);
    }

    private Document requireDocument(Document document) {
        if (document == null) throw new ApiException(HttpStatus.NOT_FOUND, "文档不存在");
        return document;
    }

    private Document idleDocument(Document loaded) {
        Document document = requireDocument(loaded);
        if (document.status() == Status.PENDING || document.status() == Status.PROCESSING) {
            throw new ApiException(HttpStatus.CONFLICT, "请等待当前版本处理结束");
        }
        return document;
    }

    private String fileName(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\") || name.length() > 200
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "文件名称无效");
        }
        if (!name.contains(".") || !FORMATS.contains(DocumentParser.extension(name))) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "支持 PDF、DOCX、TXT 和 Markdown");
        }
        if (file.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "请选择非空文件");
        return name;
    }

    record JobClaim(Job job, boolean busy) {}
}
