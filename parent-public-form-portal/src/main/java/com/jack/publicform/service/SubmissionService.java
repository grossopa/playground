package com.jack.publicform.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.repo.SubmissionRepository;
import com.jack.publicform.repo.SubmissionRepository.RecentSubmission;

import io.micrometer.core.instrument.MeterRegistry;

@Service
public class SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);
    private static final int MAX_REFERENCE_ATTEMPTS = 10;

    private final SubmissionRepository repository;
    private final AuditService audit;
    private final Clock clock;
    private final SubmissionReferenceGenerator references;
    private final TransactionTemplate nestedTx;
    private final MeterRegistry metrics;

    public SubmissionService(SubmissionRepository repository, AuditService audit, Clock clock,
                             PlatformTransactionManager transactions, SubmissionReferenceGenerator references,
                             MeterRegistry metrics) {
        this.repository = repository;
        this.audit = audit;
        this.clock = clock;
        this.references = references;
        this.nestedTx = new TransactionTemplate(transactions);
        this.nestedTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        this.metrics = metrics;
    }

    @Transactional
    public FormSubmission submit(FormDefinition form, Map<String, Object> data, String ipHash, String userAgent) {
        OffsetDateTime submittedAt = OffsetDateTime.now(clock);
        String safeUserAgent = sanitizeUserAgent(userAgent);
        for (int attempt = 1; attempt <= MAX_REFERENCE_ATTEMPTS; attempt++) {
            FormSubmission submission = new FormSubmission(
                    UUID.randomUUID().toString(),
                    references.next(),
                    form.id(),
                    form.version(),
                    data,
                    submittedAt,
                    ipHash,
                    safeUserAgent);
            if (insertSkippingDuplicateReference(submission)) {
                audit.record(AuditService.PUBLIC_ACTOR, "SUBMISSION_RECEIVED", "form", form.id(),
                        "ref=" + submission.reference() + " version=" + form.version(), ipHash);
                metrics.counter("portal.submissions.accepted", "form", form.slug()).increment();
                return submission;
            }
            log.warn("Submission reference collision formId={} attempt={}", form.id(), attempt);
        }
        throw new IllegalStateException("Unable to allocate a unique submission reference");
    }

    // Each attempt runs in a savepoint so a duplicate reference only rolls back that attempt,
    // keeping the surrounding transaction (and PostgreSQL session) usable for the next try.
    private boolean insertSkippingDuplicateReference(FormSubmission submission) {
        try {
            nestedTx.executeWithoutResult(status -> repository.insert(submission));
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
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

    private static String sanitizeUserAgent(String userAgent) {
        String cleaned = Texts.singleLine(userAgent);
        if (cleaned == null || cleaned.isEmpty()) {
            return null;
        }
        return Texts.truncate(cleaned, 255);
    }
}
