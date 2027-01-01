package com.growfin.export.dto;

import java.time.OffsetDateTime;

public record UserResponse(
        long id,
        String username,
        String role,
        OffsetDateTime createdAt
) {
}
