package com.helpflow.knowledge;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.helpflow.knowledge.KnowledgeRecords.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KnowledgeRulesTest {
    private final DocumentParser parser = new DocumentParser();

    @Test
    void retainsSectionsAndUnicodeOverlap() throws Exception {
        var fragments = parser.parse("manual.md", "# 流程\n退货🚚流程".getBytes(StandardCharsets.UTF_8));
        assertThat(fragments.getLast().location()).isEqualTo("流程");
        var chunks = new DocumentChunker(4, 2).split(List.of(new Fragment("流程", "退货🚚处理完成")));
        assertThat(chunks.stream().map(Chunk::text)).containsExactly("退货🚚处", "🚚处理完", "理完成");
        assertThat(chunks).allMatch(chunk -> chunk.location().equals("流程"));
        assertThatThrownBy(() -> new DocumentChunker(4, 4)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void readsDocxContentAndHeading() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var doc = new XWPFDocument()) {
            var heading = doc.createParagraph();
            heading.setStyle("Heading1");
            heading.createRun().setText("Shipment");
            doc.createParagraph().createRun().setText("Confirm the tracking number.");
            doc.write(bytes);
        }
        var sections = parser.parse("shipping.docx", bytes.toByteArray());
        assertThat(sections.getLast().location()).isEqualTo("Shipment");
        assertThat(sections.getLast().text()).contains("Confirm the tracking number.");
    }

    @Test
    void readsPdfPageTextAndPageMetadata() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var pdf = new PDDocument()) {
            var page = new PDPage();
            pdf.addPage(page);
            try (var stream = new PDPageContentStream(pdf, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(72, 720);
                stream.showText("Refund window is fourteen days.");
                stream.endText();
            }
            pdf.save(bytes);
        }
        assertThat(parser.parse("refund.pdf", bytes.toByteArray())).singleElement().satisfies(fragment -> {
            assertThat(fragment.location()).isEqualTo("第 1 页");
            assertThat(fragment.text()).contains("Refund window is fourteen days.");
        });
    }

    @Test
    void fusesByRankAndRewardsCrossLaneHits() {
        var a = source("a", 200.0);
        var b = source("b", 1.0);
        var c = source("c", 0.95);
        var fused = ReciprocalRankFusion.fuse(List.of(List.of(a, b), List.of(c, b)));
        assertThat(fused.stream().map(Source::chunkId)).containsExactly("b", "a", "c");
        assertThat(fused.getFirst().score()).isEqualTo(2.0 / 62);
    }

    private Source source(String key, double score) {
        return new Source(key, 1, 1, 1, "测试", "正文", "内容", score);
    }
}
