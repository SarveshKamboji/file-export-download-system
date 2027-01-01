package com.growfin.export.controller;

import com.growfin.export.api.CurrentUser;
import com.growfin.export.dto.CreateExportRequest;
import com.growfin.export.dto.CreateExportResponse;
import com.growfin.export.dto.DownloadUrlResponse;
import com.growfin.export.dto.ExportJobResponse;
import com.growfin.export.service.ExportJobService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import java.nio.file.Path;

@RestController
@RequestMapping("/api/exports")
public class ExportController {

    private final ExportJobService service;

    public ExportController(ExportJobService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<CreateExportResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateExportRequest request) {
        CreateExportResponse created = service.create(request, CurrentUser.subject(jwt));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(created);
    }

    @GetMapping
    ExportJobService.Page list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return service.list(CurrentUser.subject(jwt), status, from, to, page, size);
    }

    @GetMapping("/{id}")
    ExportJobResponse get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") long id) {
        return service.get(id, CurrentUser.subject(jwt));
    }

    @GetMapping("/{id}/download")
    ResponseEntity<?> download(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") long id) {
        var target = service.getDownloadTarget(id, CurrentUser.subject(jwt));
        if (target.localFile() != null) {
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/gzip"))
                    .header(
                            HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"export-" + id + ".csv.gz\""
                    )
                    .cacheControl(CacheControl.noStore())
                    .body(new FileSystemResource(target.localFile()));
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, target.redirectUrl())
                .cacheControl(CacheControl.noStore())
                .build();
    }

    @GetMapping("/{id}/download-url")
    ResponseEntity<DownloadUrlResponse> downloadUrl(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") long id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.getDownloadUrl(id, CurrentUser.subject(jwt)));
    }
}
