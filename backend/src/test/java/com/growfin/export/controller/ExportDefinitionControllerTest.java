package com.growfin.export.controller;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.FieldError;
import com.growfin.export.api.GlobalExceptionHandler;
import com.growfin.export.config.SecurityConfig;
import com.growfin.export.dto.ExportDefinitionResponse;
import com.growfin.export.dto.PreviewResponse;
import com.growfin.export.service.ExportDefinitionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ExportDefinitionController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class})
@TestPropertySource(properties = "app.security.jwt-secret=test-jwt-secret-key-at-least-32-chars-long")
class ExportDefinitionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ExportDefinitionService service;

    @Test
    void unauthenticatedRequestReturns401Json() throws Exception {
        mockMvc.perform(get("/api/export-definitions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void viewerCanReadAndPreviewButGets403OnMutatingEndpoints() throws Exception {
        var now = OffsetDateTime.now();
        when(service.get(10L))
                .thenReturn(new ExportDefinitionResponse(
                        10L, "Read", List.of("invoiceNo"), Map.of(), "CSV", now, now));
        when(service.preview(eq(10L), any()))
                .thenReturn(new PreviewResponse(List.of("invoiceNo"), List.of(List.of("INV-001"))));

        mockMvc.perform(get("/api/export-definitions/10")
                        .with(userJwt("viewer-user", "VIEWER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10));

        mockMvc.perform(post("/api/export-definitions/10/preview")
                        .with(userJwt("viewer-user", "VIEWER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.columns[0]").value("invoiceNo"));

        mockMvc.perform(post("/api/export-definitions")
                        .with(userJwt("viewer-user", "VIEWER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Blocked","columns":["invoiceNo"],"filters":{},"format":"CSV"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(put("/api/export-definitions/10")
                        .with(userJwt("viewer-user", "VIEWER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Blocked","columns":["invoiceNo"],"filters":{},"format":"CSV"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(delete("/api/export-definitions/10")
                        .with(userJwt("viewer-user", "VIEWER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void createReturns201WhenValidForAdmin() throws Exception {
        var now = OffsetDateTime.now();
        when(service.create(any(), eq("demo-user")))
                .thenReturn(new ExportDefinitionResponse(
                        10L,
                        "Overdue",
                        List.of("invoiceNo", "amount"),
                        Map.of("status", List.of("OVERDUE")),
                        "CSV",
                        now,
                        now
                ));

        mockMvc.perform(post("/api/export-definitions")
                        .with(userJwt("demo-user", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Overdue",
                                  "columns": ["invoiceNo", "amount"],
                                  "filters": {"status": ["OVERDUE"]},
                                  "format": "CSV"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.name").value("Overdue"));
    }

    @Test
    void getUpdateAndDeleteWorkForAdminOwner() throws Exception {
        var now = OffsetDateTime.now();
        var dto = new ExportDefinitionResponse(
                10L, "Updated", List.of("invoiceNo"), Map.of(), "CSV", now, now);
        when(service.get(10L)).thenReturn(dto);
        when(service.update(eq(10L), any())).thenReturn(dto);

        mockMvc.perform(get("/api/export-definitions/10")
                        .with(userJwt("demo-user", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10));

        mockMvc.perform(put("/api/export-definitions/10")
                        .with(userJwt("demo-user", "ADMIN")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/export-definitions/10")
                        .with(userJwt("demo-user", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated","columns":["invoiceNo"],"filters":{},"format":"CSV"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated"));

        mockMvc.perform(delete("/api/export-definitions/10")
                        .with(userJwt("demo-user", "ADMIN")))
                .andExpect(status().isNoContent());
        verify(service).delete(10L);
    }

    @Test
    void createReturns400WithFieldErrorsOnBeanValidationFailure() throws Exception {
        mockMvc.perform(post("/api/export-definitions")
                        .with(userJwt("demo-user", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "",
                                  "columns": [],
                                  "format": "JSON"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors").isArray())
                .andExpect(jsonPath("$.fieldErrors.length()").value(3));
    }

    @Test
    void previewReturns404WhenDefinitionMissing() throws Exception {
        when(service.preview(eq(999L), any()))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found"));

        mockMvc.perform(post("/api/export-definitions/999/preview")
                        .with(userJwt("demo-user", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.fieldErrors").isEmpty());
    }

    @Test
    void previewReturns200WithRows() throws Exception {
        when(service.preview(eq(1L), any()))
                .thenReturn(new PreviewResponse(
                        List.of("invoiceNo", "status"),
                        List.of(List.of("INV-0000001", "OVERDUE"))
                ));

        mockMvc.perform(post("/api/export-definitions/1/preview")
                        .with(userJwt("demo-user", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"filters":{"status":["OVERDUE"]}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.columns[0]").value("invoiceNo"))
                .andExpect(jsonPath("$.rows[0][1]").value("OVERDUE"));
    }

    @Test
    void listPropagatesFieldErrorsFromService() throws Exception {
        when(service.list(-1, 20))
                .thenThrow(new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "VALIDATION_FAILED",
                        "page must be 0 or more",
                        List.of(new FieldError("page", "must be 0 or more"))
                ));

        mockMvc.perform(get("/api/export-definitions?page=-1")
                        .with(userJwt("demo-user", "VIEWER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("page"));
    }

    private static SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor userJwt(String sub, String role) {
        return jwt()
                .jwt(j -> j.subject(sub).claim("role", role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
