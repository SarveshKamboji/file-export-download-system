package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.FieldError;
import com.growfin.export.config.RateLimitProperties;
import com.growfin.export.dto.CreateExportRequest;
import com.growfin.export.dto.CreateExportResponse;
import com.growfin.export.dto.DownloadUrlResponse;
import com.growfin.export.dto.ExportJobResponse;
import com.growfin.export.exception.RateLimitExceededException;
import com.growfin.export.repository.ExportDefinitionRepository;
import com.growfin.export.repository.ExportJobRepository;
import com.growfin.export.storage.FileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ExportJobService {

    public record Page(List<ExportJobResponse> items, int page, int size, long total) {
    }

    public record DownloadTarget(Path localFile, String redirectUrl) {
    }

    private record ParsedDate(OffsetDateTime timestamp, boolean dateOnly) {
    }

    private static final Set<String> ALLOWED_STATUSES = Set.of(
            "QUEUED", "RUNNING", "READY", "FAILED", "EXPIRED"
    );
    private static final Duration MAX_PRESIGN_TTL = Duration.ofMinutes(5);

    private final ExportJobRepository jobRepository;
    private final ExportDefinitionRepository definitionRepository;
    private final ExportSpecValidator validator;
    private final FileStorage fileStorage;
    private final JsonMapper json;
    private final RateLimitProperties rateLimitProperties;

    public ExportJobService(
            ExportJobRepository jobRepository,
            ExportDefinitionRepository definitionRepository,
            ExportSpecValidator validator,
            FileStorage fileStorage,
            JsonMapper json,
            RateLimitProperties rateLimitProperties) {
        this.jobRepository = jobRepository;
        this.definitionRepository = definitionRepository;
        this.validator = validator;
        this.fileStorage = fileStorage;
        this.json = json;
        this.rateLimitProperties = rateLimitProperties;
    }

    public CreateExportResponse create(CreateExportRequest request, String owner) {
        var definition = definitionRepository.findById(request.definitionId())
                .orElseThrow(ExportJobService::notFound);

        List<String> columns = json.readValue(
                definition.columnsJson(), new TypeReference<List<String>>() {});
        Map<String, Object> savedFilters = json.readValue(
                definition.filtersJson(), new TypeReference<Map<String, Object>>() {});
        Map<String, Object> mergedFilters = validator.mergeFilters(savedFilters, request.filters());

        validator.validate(columns, mergedFilters);

        if (rateLimitProperties.enabled()) {
            long activeCount = jobRepository.countActiveByOwner(owner);
            if (activeCount >= rateLimitProperties.maxActiveExports()) {
                throw new RateLimitExceededException(
                        "ACTIVE_EXPORT_LIMIT_EXCEEDED",
                        "Maximum of " + rateLimitProperties.maxActiveExports()
                                + " active export jobs allowed per user",
                        rateLimitProperties.activeExportRetryAfterSeconds()
                );
            }
        }

        var created = jobRepository.insertQueued(
                definition.id(),
                owner,
                json.writeValueAsString(columns),
                json.writeValueAsString(mergedFilters)
        );
        return new CreateExportResponse(created.id(), created.status());
    }

    public ExportJobResponse get(long id, String owner) {
        return jobRepository.find(id, owner)
                .map(ExportJobService::toResponse)
                .orElseThrow(ExportJobService::notFound);
    }

    public Page list(String owner, String status, String from, String to, int page, int size) {
        List<FieldError> errors = new ArrayList<>();

        String normalizedStatus = status == null || status.isBlank() ? null : status.trim();
        if (normalizedStatus != null && !ALLOWED_STATUSES.contains(normalizedStatus)) {
            errors.add(new FieldError("status", "must be one of QUEUED, RUNNING, READY, FAILED, EXPIRED"));
        }

        ParsedDate parsedFrom = parseOptionalDate("from", from, errors);
        ParsedDate parsedTo = parseOptionalDate("to", to, errors);

        OffsetDateTime fromInclusive = parsedFrom == null ? null : parsedFrom.timestamp();
        OffsetDateTime toBound = null;
        boolean toExclusive = false;
        if (parsedTo != null) {
            if (parsedTo.dateOnly()) {
                toBound = parsedTo.timestamp().plusDays(1);
                toExclusive = true;
            } else {
                toBound = parsedTo.timestamp();
            }
        }

        if (fromInclusive != null && parsedTo != null) {
            OffsetDateTime compareEnd = parsedTo.dateOnly()
                    ? parsedTo.timestamp().plusDays(1).minusNanos(1)
                    : parsedTo.timestamp();
            if (fromInclusive.isAfter(compareEnd)) {
                errors.add(new FieldError("from", "must be on or before to"));
            }
        }

        if (page < 0) errors.add(new FieldError("page", "must be 0 or more"));
        if (size < 1 || size > 100) errors.add(new FieldError("size", "must be between 1 and 100"));

        if (!errors.isEmpty()) {
            throw ExportSpecValidator.invalid("Invalid export filter or pagination parameters", errors);
        }

        var items = jobRepository.list(owner, normalizedStatus, fromInclusive, toBound, toExclusive, page, size)
                .stream()
                .map(ExportJobService::toResponse)
                .toList();
        long total = jobRepository.count(owner, normalizedStatus, fromInclusive, toBound, toExclusive);
        return new Page(items, page, size, total);
    }

    public DownloadUrlResponse getDownloadUrl(long id, String owner) {
        var row = requireReadyJob(id, owner);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        Duration ttl = MAX_PRESIGN_TTL;
        if (row.expiresAt() != null) {
            Duration remaining = Duration.between(now, row.expiresAt());
            if (remaining.compareTo(MAX_PRESIGN_TTL) < 0) {
                ttl = remaining;
            }
        }
        if (ttl.isNegative() || ttl.isZero()) {
            throw new ApiException(HttpStatus.GONE, "EXPORT_EXPIRED", "Export has expired");
        }

        var presigned = fileStorage.presignDownloadUrl(row.fileKey(), ttl, "export-" + row.id() + ".csv.gz");
        return new DownloadUrlResponse(presigned.url().toString(), presigned.expiresAt());
    }

    private static ParsedDate parseOptionalDate(String field, String raw, List<FieldError> errors) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return new ParsedDate(OffsetDateTime.parse(trimmed), false);
        } catch (DateTimeParseException ignored) {
            try {
                LocalDate date = LocalDate.parse(trimmed);
                return new ParsedDate(date.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime(), true);
            } catch (DateTimeParseException e) {
                errors.add(new FieldError(field, "must be an ISO date (YYYY-MM-DD) or timestamp"));
                return null;
            }
        }
    }

    private static ExportJobResponse toResponse(ExportJobRepository.Row row) {
        return new ExportJobResponse(
                row.id(),
                row.definitionId(),
                row.status(),
                row.rowCount(),
                row.fileSize(),
                row.createdAt(),
                row.finishedAt(),
                row.expiresAt(),
                row.lastError()
        );
    }

    public DownloadTarget getDownloadTarget(long id, String owner) {
        var row = requireReadyJob(id, owner);

        var localFile = fileStorage.findLocalFile(row.fileKey());
        if (localFile.isPresent()) {
            return new DownloadTarget(localFile.get(), null);
        }
        return new DownloadTarget(null, getDownloadUrl(id, owner).url());
    }

    private ExportJobRepository.Row requireReadyJob(long id, String owner) {
        var row = jobRepository.find(id, owner)
                .orElseThrow(ExportJobService::notFound);

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        boolean expiredByTime = "READY".equals(row.status())
                && row.expiresAt() != null
                && !row.expiresAt().isAfter(now);
        if ("EXPIRED".equals(row.status()) || expiredByTime) {
            throw new ApiException(HttpStatus.GONE, "EXPORT_EXPIRED", "Export has expired");
        }
        if (!"READY".equals(row.status()) || row.fileKey() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "EXPORT_NOT_READY",
                    "Export is not ready (status: " + row.status() + ")");
        }
        return row;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found");
    }
}
