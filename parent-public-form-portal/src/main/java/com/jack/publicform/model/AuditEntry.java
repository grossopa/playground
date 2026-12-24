package com.jack.publicform.model;

import java.time.OffsetDateTime;

public record AuditEntry(
        String id,
        String actor,
        String action,
        String targetType,
        String targetId,
        String detail,
        String ipHash,
        OffsetDateTime createdAt) {
}
