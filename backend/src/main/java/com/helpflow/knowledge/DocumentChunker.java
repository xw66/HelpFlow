package com.helpflow.knowledge;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

import static com.helpflow.knowledge.KnowledgeRecords.*;

@Component
class DocumentChunker {
    private final int size;
    private final int overlap;

    DocumentChunker(@Value("${helpflow.knowledge.chunk-size}") int size,
                    @Value("${helpflow.knowledge.chunk-overlap}") int overlap) {
        if (size < 4 || size > 2000 || overlap < 0 || overlap >= size) {
            throw new IllegalStateException("知识切片长度须为 4–2000，重叠长度须小于切片长度");
        }
        this.size = size;
        this.overlap = overlap;
    }

    List<Chunk> split(List<Fragment> fragments) {
        var result = new ArrayList<Chunk>();
        for (Fragment fragment : fragments) {
            String clean = fragment.text().replaceAll("[\\p{Cc}&&[^\\n\\r\\t]]", "")
                    .replaceAll("[\\t ]+", " ").replaceAll("\\R{3,}", "\n\n").strip();
            if (clean.isEmpty()) continue;
            int[] points = clean.codePoints().toArray();
            String location = fragment.location().strip();
            int[] heading = location.codePoints().limit(200).toArray();
            String label = heading.length > 0 ? new String(heading, 0, heading.length) : "正文";
            for (int start = 0; start < points.length; start += size - overlap) {
                int length = Math.min(size, points.length - start);
                result.add(new Chunk(result.size(), label, new String(points, start, length)));
                if (start + length == points.length) break;
            }
        }
        return result;
    }
}
