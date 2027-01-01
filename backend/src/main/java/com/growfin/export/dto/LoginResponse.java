package com.growfin.export.dto;

import java.time.OffsetDateTime;

public record LoginResponse(
        String token,
        OffsetDateTime expiresAt,
        String username,
        String role
) {
}
