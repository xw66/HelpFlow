package com.helpflow.knowledge;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static com.helpflow.knowledge.KnowledgeRecords.Fragment;

@Component
class DocumentParser {
    private static final int TEXT_LIMIT = 400_000;
    private static final int PDF_PAGE_LIMIT = 200;
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^#{1,6}[\t ]+(.+)$");

    DocumentParser() {
        ZipSecureFile.setMaxEntrySize(16L * 1024 * 1024);
    }

    static String extension(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    List<Fragment> parse(String name, byte[] content) throws IOException {
        return switch (extension(name)) {
            case "pdf" -> pdf(content);
            case "docx" -> docx(content);
            case "md" -> markdown(decode(content));
            case "txt" -> List.of(new Fragment("正文", decode(content)));
            default -> throw new IOException("不支持的文档格式");
        };
    }

    private List<Fragment> pdf(byte[] content) throws IOException {
        try (var pdf = Loader.loadPDF(content)) {
            int pages = pdf.getNumberOfPages();
            if (pages > PDF_PAGE_LIMIT) {
                throw new IOException("PDF 页数超过 200 页");
            }
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            var result = new ArrayList<Fragment>();
            int used = 0;
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                var output = new BoundedWriter(TEXT_LIMIT - used);
                stripper.writeText(pdf, output);
                String text = output.text.toString();
                used += text.length();
                result.add(new Fragment("第 " + page + " 页", text));
            }
            return result;
        }
    }

    private List<Fragment> docx(byte[] content) throws IOException {
        try (var doc = new XWPFDocument(new ByteArrayInputStream(content))) {
            var result = new ArrayList<Fragment>();
            var text = new StringBuilder();
            String location = "正文";
            int used = 0;
            for (var element : doc.getBodyElements()) {
                String value;
                if (element instanceof XWPFParagraph paragraph) {
                    value = paragraph.getText();
                    if (paragraph.getStyle() != null && paragraph.getStyle().matches("(?i)heading[1-9]")) {
                        result.add(new Fragment(location, text.toString()));
                        text.setLength(0);
                        location = value;
                    }
                } else if (element instanceof XWPFTable table) {
                    value = table.getText();
                } else {
                    continue;
                }
                used += value.length() + 1;
                requireSize(used);
                text.append(value).append('\n');
            }
            result.add(new Fragment(location, text.toString()));
            return result;
        }
    }

    private List<Fragment> markdown(String input) {
        var result = new ArrayList<Fragment>();
        var text = new StringBuilder();
        String location = "正文";
        for (String line : input.split("\\R", -1)) {
            var heading = MARKDOWN_HEADING.matcher(line.strip());
            if (heading.matches()) {
                result.add(new Fragment(location, text.toString()));
                text.setLength(0);
                location = heading.group(1);
            }
            text.append(line).append('\n');
        }
        result.add(new Fragment(location, text.toString()));
        return result;
    }

    private String decode(byte[] content) throws IOException {
        // A UTF-8 character requires at most four bytes.
        requireSize((content.length + 3) / 4);
        String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(content)).toString();
        requireSize(text.length());
        return text.replaceFirst("^\uFEFF", "");
    }

    private static void requireSize(int count) throws IOException {
        if (count > TEXT_LIMIT) {
            throw new IOException("提取文本超过 40 万字符");
        }
    }

    private static class BoundedWriter extends Writer {
        private final StringBuilder text = new StringBuilder();
        private final int capacity;

        private BoundedWriter(int capacity) {
            this.capacity = capacity;
        }

        @Override
        public void write(char[] chars, int offset, int length) throws IOException {
            if (text.length() + length > capacity) {
                throw new IOException("提取文本超过 40 万字符");
            }
            text.append(chars, offset, length);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }
}
