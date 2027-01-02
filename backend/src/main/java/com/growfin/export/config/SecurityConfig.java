package com.growfin.export.config;

import com.growfin.export.api.GlobalExceptionHandler;
import com.growfin.export.filter.RateLimitFilter;
import com.growfin.export.service.RateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;

@Configuration
@EnableConfigurationProperties({SecurityProperties.class, RateLimitProperties.class})
public class SecurityConfig {

    @Bean
    RateLimitService rateLimitService(RateLimitProperties rateLimitProperties) {
        return new RateLimitService(rateLimitProperties);
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JsonMapper jsonMapper,
            RateLimitService rateLimitService) throws Exception {
        AuthenticationEntryPoint jsonEntryPoint = (request, response, authException) ->
                writeError(response, request, jsonMapper, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                        "Authentication required");

        AccessDeniedHandler jsonAccessDenied = (request, response, accessDeniedException) ->
                writeError(response, request, jsonMapper, HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Insufficient permissions");

        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers("/api/users/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,
                                "/api/auth/me",
                                "/api/export-definitions/**",
                                "/api/exports/**").hasAnyRole("ADMIN", "VIEWER")
                        // Both ADMIN and VIEWER can preview definitions and trigger their own export jobs
                        .requestMatchers(HttpMethod.POST,
                                "/api/export-definitions/*/preview",
                                "/api/exports")
                        .hasAnyRole("ADMIN", "VIEWER")

                        // Only ADMIN can create, update, or delete export definitions
                        .requestMatchers(HttpMethod.POST, "/api/export-definitions").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/export-definitions/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/export-definitions/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(jsonEntryPoint)
                        .accessDeniedHandler(jsonAccessDenied))
                .addFilterAfter(
                        new RateLimitFilter(rateLimitService, jsonMapper),
                        BearerTokenAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(jsonEntryPoint)
                        .accessDeniedHandler(jsonAccessDenied))
                .build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(SecurityProperties props) {
        CorsConfiguration config = new CorsConfiguration();

        List<String> origins =
                props.allowedOrigins() == null || props.allowedOrigins().isEmpty()
                        ? List.of(
                        "http://localhost:5173",
                        "http://127.0.0.1:5173"
                )
                        : props.allowedOrigins();

        config.setAllowedOrigins(origins);

        config.setAllowedMethods(List.of(
                "GET",
                "POST",
                "PUT",
                "PATCH",
                "DELETE",
                "OPTIONS"
        ));

        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type"
        ));

        config.setExposedHeaders(List.of("Location"));

        config.setAllowCredentials(false);

        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/api/**", config);

        return source;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
        authoritiesConverter.setAuthoritiesClaimName("role");
        authoritiesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder jwtDecoder(SecurityProperties props) {
        if (hasText(props.jwkSetUri())) {
            return NimbusJwtDecoder.withJwkSetUri(props.jwkSetUri()).build();
        }
        if (hasText(props.issuerUri())) {
            return JwtDecoders.fromIssuerLocation(props.issuerUri());
        }
        if (hasText(props.jwtSecret())) {
            byte[] keyBytes = props.jwtSecret().getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < 32) {
                throw new IllegalStateException("app.security.jwt-secret must be at least 32 bytes");
            }
            var secretKey = new SecretKeySpec(keyBytes, "HmacSHA256");
            return NimbusJwtDecoder.withSecretKey(secretKey)
                    .macAlgorithm(MacAlgorithm.HS256)
                    .build();
        }
        throw new IllegalStateException(
                "Configure app.security.jwt-secret, jwk-set-uri, or issuer-uri");
    }

    private static void writeError(
            HttpServletResponse response,
            HttpServletRequest request,
            JsonMapper jsonMapper,
            HttpStatus status,
            String code,
            String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        var body = new GlobalExceptionHandler.ApiError(
                OffsetDateTime.now(),
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                request.getRequestURI(),
                List.of()
        );
        response.getWriter().write(jsonMapper.writeValueAsString(body));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
