package com.growfin.export.worker;

import com.growfin.export.repository.ExportJobRepository;
import com.growfin.export.repository.InvoiceStreamRepository;
import com.growfin.export.storage.FileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExportWorkerTest {

    @Mock
    private ExportJobRepository jobRepository;

    @Mock
    private InvoiceStreamRepository invoiceStreamRepository;

    @Mock
    private FileStorage fileStorage;

    private ExportWorker worker;

    @BeforeEach
    void setUp() {
        worker = new ExportWorker(
                jobRepository,
                invoiceStreamRepository,
                new CsvExportWriter(),
                fileStorage,
                JsonMapper.builder().build()
        );
    }

    @Test
    void pollNextJobProcessesAndMarksReady() {
        var job = jobRow(10L, 1);
        when(jobRepository.claimNextJob()).thenReturn(Optional.of(job));
        when(jobRepository.markReady(eq(10L), eq(1), eq(0L), eq("exports/10-1.csv.gz"), anyLong(), any()))
                .thenReturn(true);

        worker.pollNextJob();

        verify(fileStorage).uploadGzipCsv(eq("exports/10-1.csv.gz"), any(Path.class), anyLong(), eq("export-10.csv"));
        verify(jobRepository).markReady(eq(10L), eq(1), eq(0L), eq("exports/10-1.csv.gz"), anyLong(), any());
    }

    @Test
    void processJobDeletesOrphanUploadWhenLockLost() {
        var job = jobRow(12L, 1);
        when(jobRepository.markReady(eq(12L), eq(1), eq(0L), eq("exports/12-1.csv.gz"), anyLong(), any()))
                .thenReturn(false);

        worker.processJob(job);

        verify(fileStorage).delete("exports/12-1.csv.gz");
    }

    @Test
    void processJobRequeuesBeforeMaxAttemptsAndMarksFailedAtMaxAttempts() {
        doThrow(new RuntimeException("S3 timeout"))
                .when(fileStorage).uploadGzipCsv(any(), any(), anyLong(), any());

        worker.processJob(jobRow(15L, 1));
        verify(jobRepository).requeueWithDelay(eq(15L), eq(1), any(OffsetDateTime.class), eq("S3 timeout"));

        worker.processJob(jobRow(15L, 3));
        verify(jobRepository).markFailed(15L, 3, "S3 timeout");
    }

    @Test
    void recoverStaleAndExpireReadyJobsDelegateToRepositoryAndStorage() {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        var expired = new ExportJobRepository.Row(
                20L, 1L, "alice", "[\"id\"]", "{}", "READY", 1,
                now, null, 5L, "exports/20-1.csv.gz", 50L, now.minusMinutes(1),
                null, now.minusDays(8), now.minusDays(8)
        );
        when(jobRepository.findExpiredReadyJobs(100)).thenReturn(List.of(expired));

        worker.recoverStaleJobs();
        verify(jobRepository).failStaleJobsAtMaxAttempts(any(), eq(ExportWorker.MAX_ATTEMPTS));
        verify(jobRepository).requeueStaleJobs(any(), eq(ExportWorker.MAX_ATTEMPTS), any(), any());

        worker.expireReadyJobs();
        verify(fileStorage).delete("exports/20-1.csv.gz");
        verify(jobRepository).markExpired(20L);
    }

    private static ExportJobRepository.Row jobRow(long id, int attempts) {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        return new ExportJobRepository.Row(
                id, 1L, "alice", "[\"id\",\"invoiceNo\"]", "{}", "RUNNING", attempts,
                now, now, null, null, null, null, null, now, null
        );
    }
}
