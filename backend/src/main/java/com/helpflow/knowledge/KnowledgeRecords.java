package com.helpflow.knowledge;

import java.time.Instant;
import java.util.List;

public final class KnowledgeRecords {
    private KnowledgeRecords() {}

    public enum Visibility { STAFF, CUSTOMER }
    public enum Status { PENDING, PROCESSING, COMPLETED, FAILED }

    public record Document(long id, String name, Visibility visibility, int latestRevision,
                           Integer publishedRevision, Status status, int chunkCount, String errorMessage,
                           Instant createdAt, Instant updatedAt) {}

    public record DocumentPage(List<Document> items, long total, int page, int size) {}

    public record Version(long id, int revision, Status status, int chunkCount, String errorMessage, Instant createdAt) {}

    public record DocumentDetail(Document document, List<Version> versions) {}

    public record Fragment(String location, String text) {}

    public record Chunk(int ordinal, String location, String text) {}

    public record Source(String chunkId, long documentId, long versionId, int revision, String name,
                         String location, String text, double score) {}

    public record SearchResult(String mode, boolean rerankerEnabled, List<Source> sources) {}

    public record Answer(String mode, String answer, List<Source> sources, long elapsedMs,
                         Integer promptTokens, Integer completionTokens) {}

    public record Job(long id, long tenantId, long documentId, int revision, String name, byte[] content,
                      String processingToken) {}
}
