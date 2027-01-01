package com.growfin.export.storage;

import java.net.URL;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;

public interface FileStorage {

    record PresignedDownload(URL url, OffsetDateTime expiresAt) {
    }

    void uploadGzipCsv(String key, Path file, long sizeBytes, String downloadFilename);

    PresignedDownload presignDownloadUrl(String key, Duration ttl, String downloadFilename);

    void delete(String key);

    default Optional<Path> findLocalFile(String key) {
        return Optional.empty();
    }
}
