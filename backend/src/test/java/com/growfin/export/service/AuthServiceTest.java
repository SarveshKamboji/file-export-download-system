package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.config.SecurityProperties;
import com.growfin.export.dto.LoginRequest;
import com.growfin.export.repository.AppUserRepository;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String SECRET = "unit-test-jwt-secret-key-at-least-32-bytes";

    @Mock
    private AppUserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private JwtTokenService jwtTokenService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtTokenService = new JwtTokenService(new SecurityProperties(SECRET, 30, null, null, null, null, null));
        authService = new AuthService(userRepository, passwordEncoder, jwtTokenService);
    }

    @Test
    void loginIssuesSignedJwtWithUsernameAndRole() throws Exception {
        String hash = passwordEncoder.encode("secret123");
        when(userRepository.findByUsername("demo-user"))
                .thenReturn(Optional.of(new AppUserRepository.Row(
                        1L, "demo-user", hash, "ADMIN", OffsetDateTime.now())));

        var response = authService.login(new LoginRequest(" demo-user ", "secret123"));

        assertThat(response.username()).isEqualTo("demo-user");
        assertThat(response.role()).isEqualTo("ADMIN");
        assertThat(response.expiresAt()).isAfter(OffsetDateTime.now());

        SignedJWT parsed = SignedJWT.parse(response.token());
        assertThat(parsed.getJWTClaimsSet().getSubject()).isEqualTo("demo-user");
        assertThat(parsed.getJWTClaimsSet().getStringClaim("role")).isEqualTo("ADMIN");
    }

    @Test
    void loginRejectsUnknownUserOrWrongPassword() {
        when(userRepository.findByUsername("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> authService.login(new LoginRequest("missing", "pw")))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        String hash = passwordEncoder.encode("correct");
        when(userRepository.findByUsername("viewer-user"))
                .thenReturn(Optional.of(new AppUserRepository.Row(
                        2L, "viewer-user", hash, "VIEWER", OffsetDateTime.now())));
        assertThatThrownBy(() -> authService.login(new LoginRequest("viewer-user", "wrong")))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void jwtTokenServiceRejectsShortSecretAndUsesDefaultTtlWhenZero() {
        var shortSecretService = new JwtTokenService(
                new SecurityProperties("too-short", 0, null, null, null, null, null));
        assertThatThrownBy(() -> shortSecretService.issueToken("u", "VIEWER"))
                .isInstanceOf(IllegalStateException.class);

        var defaultTtlService = new JwtTokenService(
                new SecurityProperties(SECRET, 0, null, null, null, null, null));
        var issued = defaultTtlService.issueToken("u", "VIEWER");
        assertThat(issued.token()).isNotBlank();
        assertThat(issued.expiresAt()).isAfter(OffsetDateTime.now().plusMinutes(50));
    }
}
