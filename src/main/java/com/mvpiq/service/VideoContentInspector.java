package com.mvpiq.service;

import jakarta.ws.rs.BadRequestException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/** Inspects container signatures instead of trusting multipart metadata or filenames. */
final class VideoContentInspector {
    private VideoContentInspector() {}
    record DetectedVideo(String mimeType, String extension) {}

    static DetectedVideo inspect(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() < 12) {
            throw new BadRequestException("Video file is empty or too small");
        }
        byte[] header = new byte[12];
        try (FileInputStream input = new FileInputStream(file)) {
            if (input.readNBytes(header, 0, header.length) != header.length) {
                throw new BadRequestException("Video file header is incomplete");
            }
        }
        if (header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p') {
            String brand = new String(header, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
            return "qt  ".equals(brand)
                    ? new DetectedVideo("video/quicktime", ".mov")
                    : new DetectedVideo("video/mp4", ".mp4");
        }
        if ((header[0] & 0xff) == 0x1a && (header[1] & 0xff) == 0x45
                && (header[2] & 0xff) == 0xdf && (header[3] & 0xff) == 0xa3) {
            return new DetectedVideo("video/webm", ".webm");
        }
        if (header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'A' && header[9] == 'V' && header[10] == 'I' && header[11] == ' ') {
            return new DetectedVideo("video/x-msvideo", ".avi");
        }
        throw new BadRequestException("Unsupported or invalid video format");
    }
}
