package com.helpflow.knowledge;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

import static com.helpflow.knowledge.KnowledgeRecords.Source;

final class ReciprocalRankFusion {
    private static final int OFFSET = 60;

    private ReciprocalRankFusion() {}

    static List<Source> fuse(List<List<Source>> lanes) {
        var sources = new HashMap<String, Source>();
        var scores = new HashMap<String, Double>();
        for (var lane : lanes) {
            for (int i = 0; i < lane.size(); i++) {
                Source source = lane.get(i);
                sources.putIfAbsent(source.chunkId(), source);
                scores.merge(source.chunkId(), 1.0 / (OFFSET + i + 1), Double::sum);
            }
        }
        return sources.values().stream().map(source -> new Source(source.chunkId(), source.documentId(),
                        source.versionId(), source.revision(), source.name(), source.location(), source.text(),
                        scores.get(source.chunkId())))
                .sorted(Comparator.comparingDouble(Source::score).reversed().thenComparing(Source::chunkId))
                .toList();
    }
}
