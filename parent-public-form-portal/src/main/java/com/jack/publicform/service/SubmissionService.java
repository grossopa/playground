package com.jack.publicform.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.repo.SubmissionRepository;
import com.jack.publicform.repo.SubmissionRepository.RecentSubmission;

@Service
public class SubmissionService {

    private final SubmissionRepository repository;
    private final AuditService audit;
    private final Clock clock;

    public SubmissionService(SubmissionRepository repository, AuditService audit, Clock clock) {
        this.repository = repository;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public FormSubmission submit(FormDefinition form, Map<String, Object> data, String ipHash, String userAgent) {
        FormSubmission submission = new FormSubmission(
                UUID.randomUUID().toString(),
                uniqueReference(),
                form.id(),
                form.version(),
                data,
                OffsetDateTime.now(clock),
                ipHash,
                sanitizeUserAgent(userAgent));
        repository.insert(submission);
        audit.record("public", "SUBMISSION_RECEIVED", "form", form.id(),
                "ref=" + submission.reference() + " version=" + form.version(), ipHash);
        return submission;
    }

    public Optional<FormSubmission> findById(String id) {
        return repository.findById(id);
    }

    public List<FormSubmission> findByFormId(String formId, int limit, int offset) {
        return repository.findByFormId(formId, limit, offset);
    }

    public List<FormSubmission> findAllByFormId(String formId) {
        return repository.findAllByFormId(formId);
    }

    public long countByFormId(String formId) {
        return repository.countByFormId(formId);
    }

    public long countAll() {
        return repository.countAll();
    }

    public long countSince(OffsetDateTime since) {
        return repository.countSince(since);
    }

    public List<RecentSubmission> findRecent(int limit) {
        return repository.findRecent(limit);
    }

    private String uniqueReference() {
        for (int attempt = 0; attempt < 10; attempt++) {
            String reference = RandomCodes.reference();
            if (!repository.existsByReference(reference)) {
                return reference;
            }
        }
        throw new IllegalStateException("Unable to allocate a unique submission reference");
    }

    private static String sanitizeUserAgent(String userAgent) {
        String cleaned = Texts.singleLine(userAgent);
        if (cleaned == null || cleaned.isEmpty()) {
            return null;
        }
        return Texts.truncate(cleaned, 255);
    }
}
