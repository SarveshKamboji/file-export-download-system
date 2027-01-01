package com.growfin.export.service;

import com.growfin.export.config.SecurityProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;

@Service
public class JwtTokenService {

    public record IssuedToken(String token, OffsetDateTime expiresAt) {
    }

    private static final long DEFAULT_TTL_MINUTES = 60L;

    private final SecurityProperties props;

    public JwtTokenService(SecurityProperties props) {
        this.props = props;
    }

    public IssuedToken issueToken(String username, String role) {
        if (props.jwtSecret() == null || props.jwtSecret().getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.security.jwt-secret must be at least 32 bytes to issue tokens");
        }
        long ttlMinutes = props.jwtTtlMinutes() > 0 ? props.jwtTtlMinutes() : DEFAULT_TTL_MINUTES;
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(ttlMinutes * 60L);

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(username)
                .claim("role", role)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(exp))
                .build();

        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(props.jwtSecret().getBytes(StandardCharsets.UTF_8)));
            return new IssuedToken(jwt.serialize(), OffsetDateTime.ofInstant(exp, ZoneOffset.UTC));
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to sign JWT token", e);
        }
    }
}
