package com.jack.publicform.model;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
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

    public FormSubmission {
        data = Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }
}
