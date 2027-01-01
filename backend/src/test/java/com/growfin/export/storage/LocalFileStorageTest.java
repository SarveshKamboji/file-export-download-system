package com.growfin.export.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void uploadPresignAndDeleteLifecycle() throws Exception {
        var storage = new LocalFileStorage(new StorageProperties(
                "local", null, null, "exports", "us-east-1", null, null, true, tempDir.toString()
        ));
        Path src = Files.createTempFile(tempDir, "src", ".csv.gz");
        Files.writeString(src, "gz-bytes");

        storage.uploadGzipCsv("exports/1-1.csv.gz", src, 8L, "export-1.csv");
        Path stored = storage.resolveKey("exports/1-1.csv.gz");
        assertThat(Files.exists(stored)).isTrue();

        var presigned = storage.presignDownloadUrl("exports/1-1.csv.gz", Duration.ofMinutes(5), "export-1.csv");
        assertThat(presigned.url().toString()).contains("1-1.csv.gz");

        storage.delete("exports/1-1.csv.gz");
        assertThat(Files.exists(stored)).isFalse();
    }

    @Test
    void rejectsPathTraversalKeys() {
        var storage = new LocalFileStorage(new StorageProperties(
                "local", null, null, "exports", "us-east-1", null, null, true, tempDir.toString()
        ));

        assertThatThrownBy(() -> storage.resolveKey("../escape.txt"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
