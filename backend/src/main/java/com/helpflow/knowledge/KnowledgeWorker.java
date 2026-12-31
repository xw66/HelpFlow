package com.helpflow.knowledge;

import com.helpflow.ai.ModelProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.util.List;

import static com.helpflow.knowledge.KnowledgeRecords.*;

@Component
public class KnowledgeWorker {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeWorker.class);
    private static final int BATCH = 32;
    private final KnowledgeDocuments documents;
    private final DocumentParser parser;
    private final DocumentChunker chunker;
    private final ModelProvider models;
    private final KnowledgeIndex index;

    KnowledgeWorker(KnowledgeDocuments documents, DocumentParser parser, DocumentChunker chunker,
                    ModelProvider models, KnowledgeIndex index) {
        this.documents = documents;
        this.parser = parser;
        this.chunker = chunker;
        this.models = models;
        this.index = index;
    }

    public boolean process(long tenant, long version) {
        var claim = documents.claim(tenant, version);
        if (claim.busy()) return false;
        Job job = claim.job();
        if (job == null) return true;
        List<Chunk> chunks;
        try {
            chunks = chunker.split(parser.parse(job.name(), job.content()));
        } catch (IOException | RuntimeException failure) {
            fail(job, "文件解析失败。请检查格式、文本编码和文档大小。", failure);
            return true;
        }
        if (chunks.isEmpty() || chunks.size() > 1200) {
            documents.fail(job, "未提取到文本，或切片数超过 1200。");
            return true;
        }
        try {
            for (int offset = 0; offset < chunks.size(); offset += BATCH) {
                if (!documents.renew(job)) return false;
                List<Chunk> batch = chunks.subList(offset, Math.min(chunks.size(), offset + BATCH));
                index.write(job, batch, models.embed(batch.stream().map(Chunk::text).toList()));
            }
            documents.publish(job, chunks, index.profile());
        } catch (IOException | RuntimeException failure) {
            fail(job, "向量化或索引失败，请检查模型与搜索服务后重试。", failure);
        }
        return true;
    }

    private void fail(Job job, String message, Exception failure) {
        String cause = failure.getClass().getSimpleName();
        if (failure instanceof RestClientResponseException response) cause += " HTTP " + response.getStatusCode().value();
        log.warn("Knowledge version processing failed. tenant={} document={} revision={} cause={}",
                job.tenantId(), job.documentId(), job.revision(), cause);
        documents.fail(job, message);
    }
}
