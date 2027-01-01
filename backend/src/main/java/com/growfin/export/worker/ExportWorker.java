package com.growfin.export.worker;

import com.growfin.export.query.ExportColumn;
import com.growfin.export.query.ExportFilters;
import com.growfin.export.query.InvoiceQuery;
import com.growfin.export.repository.ExportJobRepository;
import com.growfin.export.repository.InvoiceStreamRepository;
import com.growfin.export.storage.FileStorage;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class ExportWorker {

    private static final Logger log = LoggerFactory.getLogger(ExportWorker.class);

    static final int MAX_ATTEMPTS = 3;
    static final Duration FIRST_RETRY_DELAY = Duration.ofSeconds(30);
    static final Duration SECOND_RETRY_DELAY = Duration.ofMinutes(2);
    static final Duration STALE_LOCK_THRESHOLD = Duration.ofMinutes(2);
    static final Duration RETENTION_PERIOD = Duration.ofDays(7);
    private static final int EXPIRY_BATCH_SIZE = 100;
    private static final int MAX_ERROR_LENGTH = 500;
    private static final String TEMP_PREFIX = "export-job-";
    private static final String TEMP_SUFFIX = ".csv.gz";

    private record ActiveJob(long id, int attempts) {
    }

    private final ExportJobRepository jobRepository;
    private final InvoiceStreamRepository invoiceStreamRepository;
    private final ExportFormatWriter csvWriter;
    private final FileStorage fileStorage;
    private final JsonMapper json;
    private final AtomicReference<ActiveJob> activeJob = new AtomicReference<>();

    public ExportWorker(
            ExportJobRepository jobRepository,
            InvoiceStreamRepository invoiceStreamRepository,
            ExportFormatWriter csvWriter,
            FileStorage fileStorage,
            JsonMapper json) {
        this.jobRepository = jobRepository;
        this.invoiceStreamRepository = invoiceStreamRepository;
        this.csvWriter = csvWriter;
        this.fileStorage = fileStorage;
        this.json = json;
    }

    @PostConstruct
    void cleanupLeftoverTempFiles() {
        Path tmpDir = Path.of(System.getProperty("java.io.tmpdir"));
        try (var stream = Files.list(tmpDir)) {
            stream.filter(p -> {
                        String name = p.getFileName().toString();
                        return name.startsWith(TEMP_PREFIX) && name.endsWith(TEMP_SUFFIX);
                    })
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException e) {
                            log.warn("Failed to delete leftover temp file {}", p, e);
                        }
                    });
        } catch (IOException e) {
            log.warn("Failed to scan temp directory for leftover export files", e);
        }
    }

    @Scheduled(fixedDelayString = "${app.worker.poll-interval-ms:1000}")
    public void pollNextJob() {
        jobRepository.claimNextJob().ifPresent(this::processJob);
    }

    @Scheduled(fixedDelayString = "${app.worker.heartbeat-interval-ms:30000}")
    public void sendHeartbeat() {
        ActiveJob job = activeJob.get();
        if (job != null) {
            jobRepository.refreshHeartbeat(job.id(), job.attempts());
        }
    }

    @Scheduled(fixedDelayString = "${app.worker.recovery-interval-ms:30000}")
    public void recoverStaleJobs() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime staleBefore = now.minus(STALE_LOCK_THRESHOLD);
        int failed = jobRepository.failStaleJobsAtMaxAttempts(staleBefore, MAX_ATTEMPTS);
        int requeued = jobRepository.requeueStaleJobs(
                staleBefore,
                MAX_ATTEMPTS,
                now.plus(FIRST_RETRY_DELAY),
                now.plus(SECOND_RETRY_DELAY)
        );
        if (failed > 0 || requeued > 0) {
            log.warn("Recovered stale export jobs: requeued={}, failed={}", requeued, failed);
        }
    }

    @Scheduled(fixedDelayString = "${app.worker.expiry-interval-ms:60000}")
    public void expireReadyJobs() {
        List<ExportJobRepository.Row> expiredJobs = jobRepository.findExpiredReadyJobs(EXPIRY_BATCH_SIZE);
        for (ExportJobRepository.Row job : expiredJobs) {
            try {
                if (job.fileKey() != null) {
                    fileStorage.delete(job.fileKey());
                }
                jobRepository.markExpired(job.id());
            } catch (Exception e) {
                log.warn("Failed to expire export job {}", job.id(), e);
            }
        }
    }

    void processJob(ExportJobRepository.Row job) {
        activeJob.set(new ActiveJob(job.id(), job.attempts()));
        Path tempFile = null;
        String uploadedKey = null;
        try {
            List<String> columnKeys = json.readValue(
                    job.columnsJson(), new TypeReference<List<String>>() {});
            List<ExportColumn> columns = columnKeys.stream().map(ExportColumn::fromKey).toList();
            ExportFilters filters = json.readValue(job.filtersJson(), ExportFilters.class);
            InvoiceQuery query = InvoiceQuery.of(columns, filters);

            tempFile = Files.createTempFile(TEMP_PREFIX + job.id() + "-", TEMP_SUFFIX);
            ExportFormatWriter.ExportWriteResult writeResult = csvWriter.write(
                    columns,
                    tempFile,
                    consumer -> invoiceStreamRepository.stream(query, columns.size(), consumer)
            );

            String objectKey = "exports/" + job.id() + "-" + job.attempts() + ".csv.gz";
            String downloadFilename = "export-" + job.id() + ".csv";
            fileStorage.uploadGzipCsv(objectKey, tempFile, writeResult.compressedSizeBytes(), downloadFilename);
            uploadedKey = objectKey;

            OffsetDateTime expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plus(RETENTION_PERIOD);
            boolean marked = jobRepository.markReady(
                    job.id(),
                    job.attempts(),
                    writeResult.rowCount(),
                    objectKey,
                    writeResult.compressedSizeBytes(),
                    expiresAt
            );
            if (!marked) {
                log.warn("Job {} attempt {} finished after lock was lost; cleaning up {}",
                        job.id(), job.attempts(), objectKey);
                safeDeleteObject(uploadedKey);
            }
        } catch (Exception ex) {
            log.error("Export job {} attempt {} failed", job.id(), job.attempts(), ex);
            if (uploadedKey != null) {
                safeDeleteObject(uploadedKey);
            }
            handleFailure(job, ex);
        } finally {
            activeJob.set(null);
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException e) {
                    log.warn("Failed to delete temp file {}", tempFile, e);
                }
            }
        }
    }

    private void handleFailure(ExportJobRepository.Row job, Exception ex) {
        String errorMessage = truncateError(ex);
        if (job.attempts() < MAX_ATTEMPTS) {
            Duration delay = job.attempts() == 1 ? FIRST_RETRY_DELAY : SECOND_RETRY_DELAY;
            OffsetDateTime nextAttempt = OffsetDateTime.now(ZoneOffset.UTC).plus(delay);
            jobRepository.requeueWithDelay(job.id(), job.attempts(), nextAttempt, errorMessage);
        } else {
            jobRepository.markFailed(job.id(), job.attempts(), errorMessage);
        }
    }

    private void safeDeleteObject(String key) {
        try {
            fileStorage.delete(key);
        } catch (Exception e) {
            log.warn("Failed to delete orphaned storage object {}", key, e);
        }
    }

    static String truncateError(Throwable ex) {
        String msg = ex.getMessage();
        if (msg == null || msg.isBlank()) {
            msg = ex.getClass().getSimpleName();
        }
        return msg.length() <= MAX_ERROR_LENGTH ? msg : msg.substring(0, MAX_ERROR_LENGTH);
    }
}
