package com.growfin.export.controller;

import com.growfin.export.api.GlobalExceptionHandler;
import com.growfin.export.config.SecurityConfig;
import com.growfin.export.dto.UserResponse;
import com.growfin.export.service.UserManagementService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class})
@TestPropertySource(properties = "app.security.jwt-secret=test-jwt-secret-key-at-least-32-chars-long")
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserManagementService service;

    @Test
    void viewerIsForbiddenFromAllUserManagementEndpoints() throws Exception {
        mockMvc.perform(get("/api/users").with(userJwt("viewer-user", "VIEWER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/users")
                        .with(userJwt("viewer-user", "VIEWER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"emp1\",\"password\":\"secret123\",\"role\":\"VIEWER\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/users/emp1").with(userJwt("viewer-user", "VIEWER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanListCreateAndDeleteUsers() throws Exception {
        var now = OffsetDateTime.now();
        when(service.listUsers()).thenReturn(List.of(new UserResponse(1L, "demo-user", "ADMIN", now)));
        when(service.createUser(any())).thenReturn(new UserResponse(2L, "emp1", "VIEWER", now));

        mockMvc.perform(get("/api/users").with(userJwt("demo-user", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("demo-user"));

        mockMvc.perform(post("/api/users")
                        .with(userJwt("demo-user", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"emp1\",\"password\":\"secret123\",\"role\":\"VIEWER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("emp1"))
                .andExpect(jsonPath("$.role").value("VIEWER"));

        mockMvc.perform(delete("/api/users/emp1").with(userJwt("demo-user", "ADMIN")))
                .andExpect(status().isNoContent());
        verify(service).deleteUser("emp1", "demo-user");
    }

    @Test
    void corsPreflightAllowsFrontendDevOrigin() throws Exception {
        mockMvc.perform(options("/api/users")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    private static SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor userJwt(String sub, String role) {
        return jwt()
                .jwt(j -> j.subject(sub).claim("role", role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
