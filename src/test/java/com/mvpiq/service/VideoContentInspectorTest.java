package com.mvpiq.service;

import jakarta.ws.rs.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VideoContentInspectorTest {
    @TempDir Path tempDir;

    @Test
    void recognizesMp4ByContainerSignatureNotFilename() throws Exception {
        Path file = tempDir.resolve("misleading.txt");
        Files.write(file, new byte[]{0,0,0,16,'f','t','y','p','i','s','o','m'});
        var result = VideoContentInspector.inspect(file.toFile());
        assertEquals("video/mp4", result.mimeType());
        assertEquals(".mp4", result.extension());
    }

    @Test
    void recognizesWebmContainer() throws Exception {
        Path file = tempDir.resolve("clip.bin");
        Files.write(file, new byte[]{0x1a,0x45,(byte)0xdf,(byte)0xa3,0,0,0,0,0,0,0,0});
        assertEquals("video/webm", VideoContentInspector.inspect(file.toFile()).mimeType());
    }

    @Test
    void rejectsSpoofedOrUnsupportedContent() throws Exception {
        Path file = tempDir.resolve("fake.mp4");
        Files.write(file, "not a video!".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(BadRequestException.class, () -> VideoContentInspector.inspect(file.toFile()));
    }

    @Test
    void rejectsShortFiles() throws Exception {
        Path file = tempDir.resolve("short.mp4");
        Files.write(file, new byte[]{1,2,3});
        assertThrows(BadRequestException.class, () -> VideoContentInspector.inspect(file.toFile()));
    }
}
