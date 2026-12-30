package com.jack.publicform.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jack.publicform.form.FormPatterns;
import com.jack.publicform.form.FormRequest;
import com.jack.publicform.form.FormSchemaValidator;
import com.jack.publicform.form.SchemaValidationException;
import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormStatus;
import com.jack.publicform.repo.FormRepository;
import com.jack.publicform.repo.SubmissionRepository;
import com.jack.publicform.web.ApiException;

@Service
public class FormService {

    private static final Set<String> RESERVED_SLUGS = Set.of(
            "admin", "api", "f", "css", "js", "error", "login", "logout",
            "favicon.ico", "favicon.svg", "robots.txt", "health", "assets", "static");

    private final FormRepository forms;
    private final SubmissionRepository submissions;
    private final FormSchemaValidator schemaValidator;
    private final AuditService audit;
    private final Messages messages;
    private final Clock clock;

    public FormService(FormRepository forms, SubmissionRepository submissions,
                       FormSchemaValidator schemaValidator, AuditService audit, Messages messages, Clock clock) {
        this.forms = forms;
        this.submissions = submissions;
        this.schemaValidator = schemaValidator;
        this.audit = audit;
        this.messages = messages;
        this.clock = clock;
    }

    public Optional<FormDefinition> findById(String id) {
        return forms.findById(id);
    }

    public Optional<FormDefinition> findBySlug(String slug) {
        return forms.findBySlug(slug);
    }

    public List<FormDefinition> listPage(int limit, int offset) {
        return forms.findPage(limit, offset);
    }

    public List<FormDefinition> listRecent(int limit) {
        return forms.findRecent(limit);
    }

    public long countForms() {
        return forms.count();
    }

    public Map<FormStatus, Long> formStatusCounts() {
        return forms.countByStatus();
    }

    public List<String> allSchemaJson() {
        return forms.findAllSchemaJson();
    }

    public List<FormDefinition> listPublished() {
        return forms.findPublished();
    }

    public Map<String, Long> submissionCounts(Collection<String> formIds) {
        return submissions.countByFormIds(formIds);
    }

    @Transactional
    public FormDefinition create(FormRequest request, String actor, String ipHash) {
        FormSchemaValidator.ValidatedForm validated = schemaValidator.validate(request);
        String slug = resolveNewSlug(request.slug(), validated.title());
        OffsetDateTime now = OffsetDateTime.now(clock);
        FormDefinition form = new FormDefinition(
                UUID.randomUUID().toString(), slug, validated.title(), validated.description(),
                FormStatus.DRAFT, validated.schema(), validated.settings(), 1, actor,
                now, now, null, null);
        forms.insert(form);
        audit.record(actor, "FORM_CREATED", "form", form.id(),
                "slug=" + slug + " title=" + form.title(), ipHash);
        return form;
    }

    @Transactional
    public FormDefinition update(String id, FormRequest request, String actor, String ipHash) {
        FormDefinition existing = requireForm(id);
        if (request.version() != null && request.version() != existing.version()) {
            throw versionConflict();
        }
        FormSchemaValidator.ValidatedForm validated = schemaValidator.validate(request);
        String slug = existing.slug();
        String requestedSlug = normalizeSlugInput(request.slug());
        if (!requestedSlug.isEmpty() && !requestedSlug.equals(existing.slug())) {
            if (existing.status() != FormStatus.DRAFT) {
                throw ApiException.badRequest(messages.get("api.form.slugLocked"));
            }
            ensureSlugAvailable(requestedSlug);
            slug = requestedSlug;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        FormDefinition updated = new FormDefinition(
                existing.id(), slug, validated.title(), validated.description(), existing.status(),
                validated.schema(), validated.settings(), existing.version() + 1, existing.createdBy(),
                existing.createdAt(), now, existing.publishedAt(), existing.closedAt());
        if (!forms.update(updated, existing.version())) {
            throw versionConflict();
        }
        audit.record(actor, "FORM_UPDATED", "form", id, "version=" + updated.version() + " slug=" + slug, ipHash);
        return updated;
    }

    @Transactional
    public FormDefinition publish(String id, String actor, String ipHash) {
        FormDefinition existing = requireForm(id);
        if (existing.status() != FormStatus.DRAFT) {
            throw ApiException.conflict(messages.get("api.form.publishOnlyDraft"));
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        return applyTransition(existing, FormStatus.PUBLISHED, now, now, null, "FORM_PUBLISHED", actor, ipHash);
    }

    @Transactional
    public FormDefinition close(String id, String actor, String ipHash) {
        FormDefinition existing = requireForm(id);
        if (existing.status() != FormStatus.PUBLISHED) {
            throw ApiException.conflict(messages.get("api.form.closeOnlyPublished"));
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        return applyTransition(existing, FormStatus.CLOSED, now, existing.publishedAt(), now,
                "FORM_CLOSED", actor, ipHash);
    }

    @Transactional
    public FormDefinition reopen(String id, String actor, String ipHash) {
        FormDefinition existing = requireForm(id);
        if (existing.status() != FormStatus.CLOSED) {
            throw ApiException.conflict(messages.get("api.form.reopenOnlyClosed"));
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        return applyTransition(existing, FormStatus.PUBLISHED, now, existing.publishedAt(), null,
                "FORM_REOPENED", actor, ipHash);
    }

    @Transactional
    public void delete(String id, String actor, String ipHash) {
        FormDefinition existing = requireForm(id);
        if (existing.status() != FormStatus.DRAFT) {
            throw ApiException.conflict(messages.get("api.form.deleteOnlyDraft"));
        }
        if (submissions.countByFormId(id) > 0) {
            throw ApiException.conflict(messages.get("api.form.hasSubmissions"));
        }
        if (!forms.deleteDraft(id, existing.version())) {
            throw versionConflict();
        }
        audit.record(actor, "FORM_DELETED", "form", id,
                "slug=" + existing.slug() + " title=" + existing.title(), ipHash);
    }

    private FormDefinition requireForm(String id) {
        return forms.findById(id).orElseThrow(() -> ApiException.notFound(messages.get("api.form.notFound")));
    }

    private ApiException versionConflict() {
        return ApiException.conflict(messages.get("api.form.versionConflict"));
    }

    private FormDefinition applyTransition(FormDefinition f, FormStatus status, OffsetDateTime now,
                                           OffsetDateTime publishedAt, OffsetDateTime closedAt,
                                           String auditAction, String actor, String ipHash) {
        FormDefinition updated = new FormDefinition(f.id(), f.slug(), f.title(), f.description(), status,
                f.schema(), f.settings(), f.version() + 1, f.createdBy(), f.createdAt(), now,
                publishedAt, closedAt);
        if (!forms.update(updated, f.version())) {
            throw versionConflict();
        }
        audit.record(actor, auditAction, "form", updated.id(), "slug=" + updated.slug(), ipHash);
        return updated;
    }

    private String resolveNewSlug(String requested, String title) {
        String normalized = normalizeSlugInput(requested);
        if (!normalized.isEmpty()) {
            ensureSlugAvailable(normalized);
            return normalized;
        }
        String base = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (base.length() > 40) {
            base = base.substring(0, 40).replaceAll("-+$", "");
        }
        if (base.length() < 2 || !base.matches(".*[a-z].*")) {
            base = "form-" + RandomCodes.code(RandomCodes.LOWERCASE_ALPHABET, 4);
        }
        String candidate = base;
        for (int attempt = 0; attempt < 20 && (RESERVED_SLUGS.contains(candidate) || forms.slugExists(candidate)); attempt++) {
            String suffix = "-" + RandomCodes.code(RandomCodes.LOWERCASE_ALPHABET, 4);
            String prefix = base.length() + suffix.length() > 60 ? base.substring(0, 60 - suffix.length()) : base;
            candidate = prefix + suffix;
        }
        validateSlug(candidate);
        if (forms.slugExists(candidate)) {
            throw ApiException.conflict(messages.get("api.form.slugNotUnique"));
        }
        return candidate;
    }

    private static String normalizeSlugInput(String slug) {
        return slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT);
    }

    private void ensureSlugAvailable(String slug) {
        validateSlug(slug);
        if (forms.slugExists(slug)) {
            throw ApiException.conflict(messages.get("api.form.slugTaken"));
        }
    }

    private void validateSlug(String slug) {
        if (!FormPatterns.SLUG_PATTERN.matcher(slug).matches()) {
            throw ApiException.badRequest(messages.get("api.form.slugInvalid"));
        }
        if (RESERVED_SLUGS.contains(slug)) {
            throw ApiException.badRequest(messages.get("api.form.slugReserved"));
        }
    }
}
