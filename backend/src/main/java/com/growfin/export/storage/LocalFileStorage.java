package com.growfin.export.storage;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

@Service
@ConditionalOnProperty(name = "app.storage.mode", havingValue = "local")
public class LocalFileStorage implements FileStorage {

    private final Path rootDir;

    public LocalFileStorage(StorageProperties props) {
        String dir = props.localDir() == null || props.localDir().isBlank()
                ? Path.of(System.getProperty("java.io.tmpdir"), "export-local-storage").toString()
                : props.localDir();
        this.rootDir = Path.of(dir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.rootDir);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to initialize local storage directory", e);
        }
    }

    @Override
    public void uploadGzipCsv(String key, Path file, long sizeBytes, String downloadFilename) {
        Path target = resolveKey(key);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to store local export file", e);
        }
    }

    @Override
    public PresignedDownload presignDownloadUrl(String key, Duration ttl, String downloadFilename) {
        Path target = resolveKey(key);
        Duration effectiveTtl = ttl.isNegative() || ttl.isZero() ? Duration.ofSeconds(1) : ttl;
        try {
            URI uri = target.toUri();
            return new PresignedDownload(
                    uri.toURL(),
                    OffsetDateTime.now(ZoneOffset.UTC).plus(effectiveTtl)
            );
        } catch (MalformedURLException e) {
            throw new IllegalStateException("Failed to create local file URL", e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolveKey(key));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to delete local export file", e);
        }
    }

    @Override
    public Optional<Path> findLocalFile(String key) {
        return Optional.of(resolveKey(key));
    }

    public Path resolveKey(String key) {
        Path resolved = rootDir.resolve(key).normalize();
        if (!resolved.startsWith(rootDir)) {
            throw new IllegalArgumentException("Invalid storage key: " + key);
        }
        return resolved;
    }
}
