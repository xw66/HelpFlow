package com.helpflow.knowledge;

import java.util.List;

import static com.helpflow.knowledge.KnowledgeRecords.Source;

public interface Reranker {
    List<Source> rerank(String query, List<Source> sources);
}
