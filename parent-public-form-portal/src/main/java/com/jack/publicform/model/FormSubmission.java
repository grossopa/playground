package com.jack.publicform.model;

import java.time.OffsetDateTime;
import java.util.Map;

public record FormSubmission(
        String id,
        String reference,
        String formId,
        int formVersion,
        Map<String, Object> data,
        OffsetDateTime submittedAt,
        String ipHash,
        String userAgent) {
}
