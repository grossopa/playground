package com.jack.publicform.model;

import java.time.OffsetDateTime;

public record AdminUser(
        String id,
        String username,
        String passwordHash,
        String displayName,
        boolean enabled,
        OffsetDateTime createdAt) {
}
