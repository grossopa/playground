package com.jack.publicform.model;

import java.time.OffsetDateTime;

public record FormDefinition(
        String id,
        String slug,
        String title,
        String description,
        FormStatus status,
        FormSchema schema,
        FormSettings settings,
        int version,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime publishedAt,
        OffsetDateTime closedAt) {
}
