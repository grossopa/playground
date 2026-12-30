package com.jack.publicform.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.jack.publicform.model.AuditEntry;
import com.jack.publicform.repo.AuditRepository;

@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    public static final String PUBLIC_ACTOR = "public";

    private final AuditRepository repository;
    private final Clock clock;

    public AuditService(AuditRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    // REQUIRES_NEW: a failed audit insert must not poison the caller's transaction (PostgreSQL
    // aborts the whole transaction on any statement error), and audit rows must not roll back with it.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String actor, String action, String targetType, String targetId, String detail, String ipHash) {
        try {
            repository.insert(new AuditEntry(
                    UUID.randomUUID().toString(),
                    Texts.truncate(actor, 64),
                    Texts.truncate(action, 64),
                    Texts.truncate(targetType, 32),
                    Texts.truncate(targetId, 64),
                    Texts.truncate(Texts.singleLine(detail), 1000),
                    Texts.truncate(ipHash, 64),
                    OffsetDateTime.now(clock)));
        } catch (RuntimeException e) {
            log.error("Failed to write audit entry action={}: {}", action, e.toString());
        }
    }

    public List<AuditEntry> findRecent(int limit) {
        return repository.findRecent(limit);
    }
}
