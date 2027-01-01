package com.growfin.export.controller;

import com.growfin.export.api.CurrentUser;
import com.growfin.export.dto.CreateExportDefinitionRequest;
import com.growfin.export.dto.ExportDefinitionResponse;
import com.growfin.export.dto.PreviewRequest;
import com.growfin.export.dto.PreviewResponse;
import com.growfin.export.service.ExportDefinitionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequestMapping("/api/export-definitions")
public class ExportDefinitionController {

    private final ExportDefinitionService service;

    public ExportDefinitionController(ExportDefinitionService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<ExportDefinitionResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateExportDefinitionRequest request) {
        ExportDefinitionResponse created = service.create(request, CurrentUser.subject(jwt));
        return ResponseEntity.created(URI.create("/api/export-definitions/" + created.id()))
                .body(created);
    }

    @GetMapping
    ExportDefinitionService.Page list(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return service.list(page, size);
    }

    @GetMapping("/{id}")
    ExportDefinitionResponse get(@PathVariable("id") long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    ExportDefinitionResponse update(
            @PathVariable("id") long id,
            @Valid @RequestBody CreateExportDefinitionRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable("id") long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/preview")
    PreviewResponse preview(
            @PathVariable("id") long id,
            @RequestBody(required = false) PreviewRequest request) {
        return service.preview(id, request);
    }
}
