package com.growfin.export.controller;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.GlobalExceptionHandler;
import com.growfin.export.config.SecurityConfig;
import com.growfin.export.dto.CreateExportResponse;
import com.growfin.export.dto.DownloadUrlResponse;
import com.growfin.export.dto.ExportJobResponse;
import com.growfin.export.service.ExportJobService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ExportController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class})
@TestPropertySource(properties = "app.security.jwt-secret=test-jwt-secret-key-at-least-32-chars-long")
class ExportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ExportJobService service;

    @Test
    void unauthenticatedExportRequestReturns401() throws Exception {
        mockMvc.perform(get("/api/exports"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void viewerCanListTriggerAndDownload() throws Exception {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        when(service.list("viewer-user", null, null, null, 0, 20))
                .thenReturn(new ExportJobService.Page(List.of(), 0, 20, 0L));
        when(service.create(any(), eq("viewer-user")))
                .thenReturn(new CreateExportResponse(11L, "QUEUED"));
        when(service.getDownloadUrl(10L, "viewer-user"))
                .thenReturn(new DownloadUrlResponse("http://localhost:9000/exports/10-1.csv.gz", now.plusMinutes(5)));

        mockMvc.perform(get("/api/exports")
                        .with(userJwt("viewer-user", "VIEWER")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/exports")
                        .with(userJwt("viewer-user", "VIEWER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"definitionId\":1}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(11))
                .andExpect(jsonPath("$.status").value("QUEUED"));

        mockMvc.perform(get("/api/exports/10/download-url")
                        .with(userJwt("viewer-user", "VIEWER")))
                .andExpect(status().isOk());
    }

    @Test
    void createExportReturns202AcceptedForAdmin() throws Exception {
        when(service.create(any(), eq("alice")))
                .thenReturn(new CreateExportResponse(391L, "QUEUED"));

        mockMvc.perform(post("/api/exports")
                        .with(userJwt("alice", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"definitionId": 4, "filters": {"status": ["OVERDUE"]}}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(391))
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }

    @Test
    void createExportRejectsMissingDefinitionId() throws Exception {
        mockMvc.perform(post("/api/exports")
                        .with(userJwt("alice", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("definitionId"));
    }

    @Test
    void listAndGetReturnJobs() throws Exception {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        var job = new ExportJobResponse(391L, 4L, "READY", 1200L, 18000L, now, now, now.plusDays(7), null);
        when(service.list("alice", "READY", "2026-01-01", "2026-01-31", 0, 20))
                .thenReturn(new ExportJobService.Page(List.of(job), 0, 20, 1L));
        when(service.get(391L, "alice")).thenReturn(job);

        mockMvc.perform(get("/api/exports?status=READY&from=2026-01-01&to=2026-01-31")
                        .with(userJwt("alice", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(391))
                .andExpect(jsonPath("$.total").value(1));

        mockMvc.perform(get("/api/exports/391")
                        .with(userJwt("alice", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.rowCount").value(1200));
    }

    @Test
    void downloadRedirectsAndDownloadUrlReturnsJson() throws Exception {
        var expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5);
        when(service.getDownloadTarget(391L, "alice"))
                .thenReturn(new ExportJobService.DownloadTarget(null, "http://localhost:9000/exports/391-1.csv.gz"));
        when(service.getDownloadUrl(391L, "alice"))
                .thenReturn(new DownloadUrlResponse("http://localhost:9000/exports/391-1.csv.gz", expiresAt));

        mockMvc.perform(get("/api/exports/391/download")
                        .with(userJwt("alice", "VIEWER")))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "http://localhost:9000/exports/391-1.csv.gz"));

        mockMvc.perform(get("/api/exports/391/download-url")
                        .with(userJwt("alice", "VIEWER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("http://localhost:9000/exports/391-1.csv.gz"));
    }

    @Test
    void downloadReturns410WhenExpiredAnd409WhenNotReady() throws Exception {
        when(service.getDownloadTarget(1L, "alice"))
                .thenThrow(new ApiException(HttpStatus.GONE, "EXPORT_EXPIRED", "Export has expired"));
        when(service.getDownloadUrl(2L, "alice"))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "EXPORT_NOT_READY", "Not ready"));

        mockMvc.perform(get("/api/exports/1/download")
                        .with(userJwt("alice", "VIEWER")))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("EXPORT_EXPIRED"));

        mockMvc.perform(get("/api/exports/2/download-url")
                        .with(userJwt("alice", "VIEWER")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXPORT_NOT_READY"));
    }

    private static SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor userJwt(String sub, String role) {
        return jwt()
                .jwt(j -> j.subject(sub).claim("role", role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
