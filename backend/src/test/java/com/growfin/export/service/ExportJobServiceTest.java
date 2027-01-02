package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.FieldError;
import com.growfin.export.config.RateLimitProperties;
import com.growfin.export.dto.CreateExportRequest;
import com.growfin.export.exception.RateLimitExceededException;
import com.growfin.export.repository.ExportDefinitionRepository;
import com.growfin.export.repository.ExportJobRepository;
import com.growfin.export.storage.FileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExportJobServiceTest {

    @Mock
    private ExportJobRepository jobRepository;

    @Mock
    private ExportDefinitionRepository definitionRepository;

    @Mock
    private FileStorage fileStorage;

    private ExportJobService service;

    @BeforeEach
    void setUp() {
        JsonMapper mapper = JsonMapper.builder().build();
        service = new ExportJobService(
                jobRepository,
                definitionRepository,
                new ExportSpecValidator(mapper),
                fileStorage,
                mapper,
                RateLimitProperties.defaults()
        );
    }

    @Test
    void createSnapshotsColumnsAndMergedFiltersIntoQueuedJob() {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        when(definitionRepository.findById(4L))
                .thenReturn(Optional.of(new ExportDefinitionRepository.Row(
                        4L,
                        "Saved",
                        "[\"invoiceNo\",\"amount\"]",
                        "{\"status\":[\"PAID\"],\"issuedFrom\":\"2026-01-01\"}",
                        "CSV",
                        now,
                        now
                )));
        when(jobRepository.insertQueued(eq(4L), eq("alice"), any(), any()))
                .thenReturn(jobRow(391L, 4L, "alice", "QUEUED", null, null, null));

        Map<String, Object> overrides = new HashMap<>();
        overrides.put("status", List.of("OVERDUE"));
        overrides.put("issuedFrom", null);

        var created = service.create(new CreateExportRequest(4L, overrides), "alice");

        assertThat(created.id()).isEqualTo(391L);
        assertThat(created.status()).isEqualTo("QUEUED");

        ArgumentCaptor<String> filtersCaptor = ArgumentCaptor.forClass(String.class);
        verify(jobRepository).insertQueued(eq(4L), eq("alice"), eq("[\"invoiceNo\",\"amount\"]"), filtersCaptor.capture());
        assertThat(filtersCaptor.getValue()).contains("\"OVERDUE\"").doesNotContain("issuedFrom");
    }

    @Test
    void createThrows404WhenDefinitionMissing() {
        when(definitionRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateExportRequest(404L, null), "alice"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void createRejectsWhenUserHasFiveActiveJobs() {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        when(definitionRepository.findById(4L))
                .thenReturn(Optional.of(new ExportDefinitionRepository.Row(
                        4L, "Saved", "[\"invoiceNo\"]", "{}", "CSV", now, now)));
        when(jobRepository.countActiveByOwner("alice")).thenReturn(5L);

        assertThatThrownBy(() -> service.create(new CreateExportRequest(4L, null), "alice"))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> {
                    var rle = (RateLimitExceededException) ex;
                    assertThat(rle.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(rle.getCode()).isEqualTo("ACTIVE_EXPORT_LIMIT_EXCEEDED");
                    assertThat(rle.getRetryAfterSeconds()).isEqualTo(30L);
                });
    }

    @Test
    void createAllowsActiveJobsWhenRateLimitingDisabled() {
        JsonMapper mapper = JsonMapper.builder().build();
        var disabledService = new ExportJobService(
                jobRepository,
                definitionRepository,
                new ExportSpecValidator(mapper),
                fileStorage,
                mapper,
                new RateLimitProperties(false, 10, 10, 30, 5, 30)
        );
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        when(definitionRepository.findById(4L))
                .thenReturn(Optional.of(new ExportDefinitionRepository.Row(
                        4L, "Saved", "[\"invoiceNo\"]", "{}", "CSV", now, now)));
        when(jobRepository.insertQueued(eq(4L), eq("alice"), any(), any()))
                .thenReturn(jobRow(100L, 4L, "alice", "QUEUED", null, null, null));

        var created = disabledService.create(new CreateExportRequest(4L, null), "alice");
        assertThat(created.id()).isEqualTo(100L);
    }

    @Test
    void getReturnsJobOrThrows404() {
        when(jobRepository.find(10L, "alice"))
                .thenReturn(Optional.of(jobRow(10L, 4L, "alice", "READY", 100L, "exports/10-1.csv.gz",
                        OffsetDateTime.now(ZoneOffset.UTC).plusDays(7))));
        when(jobRepository.find(11L, "alice")).thenReturn(Optional.empty());

        var job = service.get(10L, "alice");
        assertThat(job.id()).isEqualTo(10L);
        assertThat(job.status()).isEqualTo("READY");
        assertThat(job.rowCount()).isEqualTo(100L);

        assertThatThrownBy(() -> service.get(11L, "alice"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void listParsesDateRangesAndValidatesInputs() {
        when(jobRepository.list(eq("alice"), eq("READY"), any(), any(), eq(true), eq(0), eq(20)))
                .thenReturn(List.of(jobRow(1L, 4L, "alice", "READY", 50L, "exports/1-1.csv.gz",
                        OffsetDateTime.now(ZoneOffset.UTC).plusDays(5))));
        when(jobRepository.count(eq("alice"), eq("READY"), any(), any(), eq(true)))
                .thenReturn(1L);

        var page = service.list("alice", "READY", "2026-01-01", "2026-01-31", 0, 20);
        assertThat(page.items()).hasSize(1);
        assertThat(page.total()).isEqualTo(1L);

        assertThatThrownBy(() -> service.list("alice", "BOGUS", "bad-date", "2026-01-01", -1, 200))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors()).contains(
                        new FieldError("status", "must be one of QUEUED, RUNNING, READY, FAILED, EXPIRED"),
                        new FieldError("from", "must be an ISO date (YYYY-MM-DD) or timestamp"),
                        new FieldError("page", "must be 0 or more"),
                        new FieldError("size", "must be between 1 and 100")
                ));

        assertThatThrownBy(() -> service.list("alice", null, "2026-02-02T10:00:00Z", "2026-02-01T10:00:00Z", 0, 20))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getFieldErrors())
                        .containsExactly(new FieldError("from", "must be on or before to")));
    }

    @Test
    void getDownloadUrlHandlesReadyExpiredAndNotReadyStates() throws Exception {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        when(jobRepository.find(1L, "alice"))
                .thenReturn(Optional.of(jobRow(1L, 4L, "alice", "READY", 50L, "exports/1-1.csv.gz", now.plusDays(3))));
        when(fileStorage.presignDownloadUrl(eq("exports/1-1.csv.gz"), eq(Duration.ofMinutes(5)), eq("export-1.csv.gz")))
                .thenReturn(new FileStorage.PresignedDownload(
                        URI.create("http://localhost:9000/exports/1-1.csv.gz?sig=abc").toURL(),
                        now.plusMinutes(5)
                ));

        var dl = service.getDownloadUrl(1L, "alice");
        assertThat(dl.url()).contains("exports/1-1.csv.gz");

        // Caps TTL when expiry is under 5 minutes
        when(jobRepository.find(2L, "alice"))
                .thenReturn(Optional.of(jobRow(2L, 4L, "alice", "READY", 50L, "exports/2-1.csv.gz", now.plusSeconds(90))));
        when(fileStorage.presignDownloadUrl(eq("exports/2-1.csv.gz"), any(Duration.class), eq("export-2.csv.gz")))
                .thenAnswer(inv -> {
                    Duration ttl = inv.getArgument(1);
                    assertThat(ttl).isLessThanOrEqualTo(Duration.ofSeconds(90));
                    return new FileStorage.PresignedDownload(
                            URI.create("http://localhost:9000/exports/2-1.csv.gz").toURL(),
                            now.plus(ttl)
                    );
                });
        assertThat(service.getDownloadUrl(2L, "alice").url()).contains("exports/2-1.csv.gz");

        // Expired by status
        when(jobRepository.find(3L, "alice"))
                .thenReturn(Optional.of(jobRow(3L, 4L, "alice", "EXPIRED", 50L, "exports/3-1.csv.gz", now.minusDays(1))));
        assertThatThrownBy(() -> service.getDownloadUrl(3L, "alice"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.GONE);

        // Expired by timestamp even if status is still READY
        when(jobRepository.find(4L, "alice"))
                .thenReturn(Optional.of(jobRow(4L, 4L, "alice", "READY", 50L, "exports/4-1.csv.gz", now.minusSeconds(5))));
        assertThatThrownBy(() -> service.getDownloadUrl(4L, "alice"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.GONE);

        // Not ready (QUEUED / FAILED)
        when(jobRepository.find(5L, "alice"))
                .thenReturn(Optional.of(jobRow(5L, 4L, "alice", "RUNNING", null, null, null)));
        assertThatThrownBy(() -> service.getDownloadUrl(5L, "alice"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    private static ExportJobRepository.Row jobRow(
            long id, long defId, String owner, String status, Long rowCount, String fileKey, OffsetDateTime expiresAt) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return new ExportJobRepository.Row(
                id, defId, owner, "[\"invoiceNo\"]", "{}", status, 1,
                now, null, rowCount, fileKey, rowCount == null ? null : rowCount * 10,
                expiresAt, null, now, "READY".equals(status) ? now : null
        );
    }
}
