package com.growfin.export.filter;

import com.growfin.export.api.GlobalExceptionHandler;
import com.growfin.export.service.RateLimitService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.regex.Pattern;

public class RateLimitFilter extends OncePerRequestFilter {

    private static final Pattern PREVIEW_PATH = Pattern.compile("^/api/export-definitions/[^/]+/preview$");

    private final RateLimitService rateLimitService;
    private final JsonMapper jsonMapper;

    public RateLimitFilter(RateLimitService rateLimitService, JsonMapper jsonMapper) {
        this.rateLimitService = rateLimitService;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        if (!rateLimitService.isEnabled() || !"POST".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        RateLimitService.Decision decision = null;
        String message = null;

        if ("/api/auth/login".equals(path)) {
            decision = rateLimitService.tryAcquireLogin(resolveClientIp(request));
            message = "Too many login attempts. Please try again later.";
        } else if ("/api/exports".equals(path)) {
            String user = resolveAuthenticatedUser();
            if (user != null) {
                decision = rateLimitService.tryAcquireExport(user);
                message = "Too many export requests. Please try again later.";
            }
        } else if (PREVIEW_PATH.matcher(path).matches()) {
            String user = resolveAuthenticatedUser();
            if (user != null) {
                decision = rateLimitService.tryAcquirePreview(user);
                message = "Too many preview requests. Please try again later.";
            }
        }

        if (decision != null && !decision.allowed()) {
            writeTooManyRequests(request, response, decision.retryAfterSeconds(), message);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String resolveAuthenticatedUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return null;
        }
        if (auth.getPrincipal() instanceof Jwt jwt && jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
            return jwt.getSubject();
        }
        String name = auth.getName();
        return name == null || name.isBlank() || "anonymousUser".equals(name) ? null : name;
    }

    private void writeTooManyRequests(
            HttpServletRequest request,
            HttpServletResponse response,
            long retryAfterSeconds,
            String message) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        var body = new GlobalExceptionHandler.ApiError(
                OffsetDateTime.now(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                "RATE_LIMITED",
                message,
                request.getRequestURI(),
                List.of()
        );
        response.getWriter().write(jsonMapper.writeValueAsString(body));
    }
}
