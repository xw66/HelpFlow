package com.helpflow.ticket;

import com.helpflow.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public record TicketUpload(String name, String mediaType, byte[] content) {
    static List<TicketUpload> read(List<MultipartFile> files) throws IOException {
        if (files == null) return List.of();
        if (files.size() > 3) throw new ApiException(HttpStatus.BAD_REQUEST, "每次最多上传 3 个附件");
        List<TicketUpload> result = new ArrayList<>();
        for (MultipartFile file : files) {
            String name = file.getOriginalFilename();
            if (name == null || name.length() > 180 || name.lastIndexOf('.') <= 0
                    || name.contains("/") || name.contains("\\") || name.contains(":")
                    || name.chars().anyMatch(Character::isISOControl)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "附件文件名无效");
            }
            if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "每个附件须大于 0 字节且不超过 2 MiB");
            }
            byte[] bytes = file.getBytes();
            String suffix = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            String type = mediaType(suffix, bytes);
            result.add(new TicketUpload(name, type, bytes));
        }
        return result;
    }

    static String mediaType(String suffix, byte[] bytes) {
        String type = switch (suffix) {
            case "png" -> matches(bytes, 0, new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a}) ? "image/png" : null;
            case "jpg", "jpeg" -> matches(bytes, 0, new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff}) ? "image/jpeg" : null;
            case "webp" -> matches(bytes, 0, ascii("RIFF")) && matches(bytes, 8, ascii("WEBP")) ? "image/webp" : null;
            case "pdf" -> matches(bytes, 0, ascii("%PDF-")) ? "application/pdf" : null;
            default -> null;
        };
        if (type == null) throw new ApiException(HttpStatus.BAD_REQUEST, "附件格式不受支持或文件内容与扩展名不符");
        return type;
    }

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    private static boolean matches(byte[] data, int offset, byte[] signature) {
        return data.length >= offset + signature.length
                && Arrays.equals(data, offset, offset + signature.length, signature, 0, signature.length);
    }
}
