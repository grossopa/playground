package com.jack.publicform.web;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.jack.publicform.form.FormTiming;
import com.jack.publicform.i18n.Messages;
import com.jack.publicform.i18n.PageI18n;
import com.jack.publicform.model.AuditEntry;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormTheme;
import com.jack.publicform.model.FormStatus;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.repo.SubmissionRepository.RecentSubmission;
import com.jack.publicform.service.AuditService;
import com.jack.publicform.service.FormService;
import com.jack.publicform.service.SubmissionService;

import tools.jackson.databind.json.JsonMapper;

@Controller
@RequestMapping("/admin")
public class AdminPageController {

    private static final int PAGE_SIZE = 20;

    public record FormRow(FormDefinition form, long submissions, String updatedAt, String publishedAt,
                          String availability, String windowText) {
    }

    public record SubmissionRow(String id, String reference, String submittedAt, String preview) {
    }

    public record AnswerRow(String label, String key, String value) {
    }

    public record RecentRow(String reference, String formId, String formTitle, String submittedAt) {
    }

    public record AuditRow(String createdAt, String actor, String action, String target, String detail,
                           String ipShort) {
    }

    private final FormService forms;
    private final SubmissionService submissions;
    private final AuditService audit;
    private final JsonMapper json;
    private final Clock clock;
    private final Messages messages;
    private final PageI18n pageI18n;
    private final FormTiming timing;
    private final Fmt fmt;

    public AdminPageController(FormService forms, SubmissionService submissions, AuditService audit,
                               JsonMapper json, Clock clock, Messages messages, PageI18n pageI18n,
                               FormTiming timing, Fmt fmt) {
        this.forms = forms;
        this.submissions = submissions;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
        this.messages = messages;
        this.pageI18n = pageI18n;
        this.timing = timing;
        this.fmt = fmt;
    }

    @GetMapping("/login")
    public String login(Authentication authentication) {
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            return "redirect:/admin";
        }
        return "admin/login";
    }

    @GetMapping
    public String dashboard(Model model) {
        Map<FormStatus, Long> statusCounts = forms.formStatusCounts();
        List<FormDefinition> recent = forms.listRecent(5);
        Map<String, Long> counts = forms.submissionCounts(recent.stream().map(FormDefinition::id).toList());
        OffsetDateTime weekAgo = OffsetDateTime.now(clock).minusDays(7);

        model.addAttribute("formTotal", statusCounts.values().stream().mapToLong(Long::longValue).sum());
        model.addAttribute("formPublished", statusCounts.getOrDefault(FormStatus.PUBLISHED, 0L));
        model.addAttribute("formDraft", statusCounts.getOrDefault(FormStatus.DRAFT, 0L));
        model.addAttribute("formClosed", statusCounts.getOrDefault(FormStatus.CLOSED, 0L));
        model.addAttribute("submissionTotal", submissions.countAll());
        model.addAttribute("submissionWeek", submissions.countSince(weekAgo));
        model.addAttribute("recentForms", recent.stream()
                .map(f -> formRow(f, counts.getOrDefault(f.id(), 0L)))
                .toList());
        model.addAttribute("recentSubmissions", submissions.findRecent(6).stream()
                .map(r -> new RecentRow(r.reference(), r.formId(), r.formTitle(), fmt.ts(r.submittedAt())))
                .toList());
        model.addAttribute("recentAudit", toAuditRows(audit.findRecent(8)));
        model.addAttribute("activeNav", "dashboard");
        return "admin/dashboard";
    }

    @GetMapping("/forms")
    public String forms(@RequestParam(name = "page", defaultValue = "1") int page, Model model) {
        long total = forms.countForms();
        int totalPages = (int) Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int current = Math.min(Math.max(1, page), totalPages);
        List<FormDefinition> pageForms = forms.listPage(PAGE_SIZE, (current - 1) * PAGE_SIZE);
        Map<String, Long> counts = forms.submissionCounts(pageForms.stream().map(FormDefinition::id).toList());
        List<FormRow> rows = pageForms.stream()
                .map(f -> formRow(f, counts.getOrDefault(f.id(), 0L)))
                .toList();
        model.addAttribute("rows", rows);
        model.addAttribute("page", current);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("total", total);
        model.addAttribute("i18nJson", pageI18n.toJson(LocaleContextHolder.getLocale()));
        model.addAttribute("activeNav", "forms");
        return "admin/forms";
    }

    @GetMapping("/forms/new")
    public String newForm(Model model) {
        FormSettings defaults = new FormSettings(messages.get("form.defaultSubmitLabel"),
                messages.get("form.defaultSuccessMessage"));
        BuilderForm data = new BuilderForm(null, "", FormStatus.DRAFT, 0, "", "", defaults, List.of(), List.of());
        model.addAttribute("builderJson", json.writeValueAsString(data));
        model.addAttribute("i18nJson", pageI18n.toJson(LocaleContextHolder.getLocale()));
        model.addAttribute("fieldTypes", FieldType.values());
        model.addAttribute("themes", FormTheme.values());
        model.addAttribute("timeZoneLabel", timing.displayZone());
        model.addAttribute("activeNav", "forms");
        return "admin/builder";
    }

    @GetMapping("/forms/{id}/edit")
    public String editForm(@PathVariable String id, Model model) {
        FormDefinition form = forms.findById(id).orElseThrow(NotFoundException::new);
        BuilderForm data = new BuilderForm(form.id(), form.slug(), form.status(), form.version(),
                form.title(), form.description(), form.settings(), form.schema().fields(),
                form.schema().effectiveLayout());
        model.addAttribute("builderJson", json.writeValueAsString(data));
        model.addAttribute("i18nJson", pageI18n.toJson(LocaleContextHolder.getLocale()));
        model.addAttribute("fieldTypes", FieldType.values());
        model.addAttribute("themes", FormTheme.values());
        model.addAttribute("timeZoneLabel", timing.displayZone());
        model.addAttribute("activeNav", "forms");
        return "admin/builder";
    }

    private FormRow formRow(FormDefinition f, long submissions) {
        String windowText = timing.windowText(f.settings());
        String availability = f.status() == FormStatus.PUBLISHED && windowText != null
                ? timing.availability(f.settings()).name() : null;
        return new FormRow(f, submissions, fmt.ts(f.updatedAt()), fmt.ts(f.publishedAt()),
                availability, windowText);
    }

    @GetMapping("/forms/{id}/submissions")
    public String submissions(@PathVariable String id,
                              @RequestParam(name = "page", defaultValue = "1") int page, Model model) {
        FormDefinition form = forms.findById(id).orElseThrow(NotFoundException::new);
        long total = submissions.countByFormId(id);
        int totalPages = (int) Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int current = Math.min(Math.max(1, page), totalPages);
        List<SubmissionRow> rows = submissions.findByFormId(id, PAGE_SIZE, (current - 1) * PAGE_SIZE).stream()
                .map(s -> new SubmissionRow(s.id(), s.reference(), fmt.ts(s.submittedAt()), summary(form, s)))
                .toList();
        model.addAttribute("form", form);
        model.addAttribute("rows", rows);
        model.addAttribute("page", current);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("total", total);
        model.addAttribute("activeNav", "forms");
        return "admin/submissions";
    }

    @GetMapping("/submissions/{id}")
    public String submissionDetail(@PathVariable String id, Model model) {
        FormSubmission submission = submissions.findById(id).orElseThrow(NotFoundException::new);
        FormDefinition form = forms.findById(submission.formId()).orElseThrow(NotFoundException::new);
        List<AnswerRow> answers = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (FieldDef field : form.schema().fields()) {
            seen.add(field.key());
            answers.add(new AnswerRow(field.label(), field.key(), displayValue(field, submission.data().get(field.key()))));
        }
        for (Map.Entry<String, Object> entry : submission.data().entrySet()) {
            if (!seen.contains(entry.getKey())) {
                answers.add(new AnswerRow(entry.getKey(), entry.getKey(), displayValue(null, entry.getValue())));
            }
        }
        model.addAttribute("submission", submission);
        model.addAttribute("form", form);
        model.addAttribute("answers", answers);
        model.addAttribute("submittedAt", fmt.ts(submission.submittedAt()));
        model.addAttribute("ipShort", Fmt.shortHash(submission.ipHash()));
        model.addAttribute("userAgent", submission.userAgent() == null ? "—" : submission.userAgent());
        model.addAttribute("activeNav", "forms");
        return "admin/submission";
    }

    @GetMapping("/audit")
    public String auditLog(Model model) {
        model.addAttribute("rows", toAuditRows(audit.findRecent(200)));
        model.addAttribute("activeNav", "audit");
        return "admin/audit";
    }

    private List<AuditRow> toAuditRows(List<AuditEntry> entries) {
        List<AuditRow> rows = new ArrayList<>();
        for (AuditEntry e : entries) {
            rows.add(new AuditRow(fmt.ts(e.createdAt()), e.actor(), e.action(), target(e),
                    e.detail() == null || e.detail().isBlank() ? "—" : e.detail(), Fmt.shortHash(e.ipHash())));
        }
        return rows;
    }

    private static String target(AuditEntry e) {
        if (e.targetType() == null && e.targetId() == null) {
            return "—";
        }
        String type = e.targetType() == null ? "" : e.targetType();
        String id = e.targetId() == null ? "" : Fmt.shortHash(e.targetId());
        return (type + " " + id).trim();
    }

    private String summary(FormDefinition form, FormSubmission s) {
        List<String> parts = new ArrayList<>();
        for (FieldDef field : form.schema().fields()) {
            String value = plainValue(field, s.data().get(field.key()));
            if (!value.isEmpty()) {
                parts.add(Fmt.truncate(value.replace('\n', ' '), 36));
                if (parts.size() == 3) {
                    break;
                }
            }
        }
        return parts.isEmpty() ? messages.get("admin.submissions.emptyPreview") : String.join(" · ", parts);
    }

    private String plainValue(FieldDef field, Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof List<?> list) {
            List<String> parts = new ArrayList<>();
            for (Object item : list) {
                if (item != null && !item.toString().isBlank()) {
                    parts.add(item.toString());
                }
            }
            return String.join(messages.get("common.listSeparator"), parts);
        }
        String text = value.toString();
        if (field != null && field.type() == FieldType.CONSENT && "1".equals(text)) {
            return messages.get("common.consented");
        }
        return text;
    }

    private String displayValue(FieldDef field, Object value) {
        String plain = plainValue(field, value);
        return plain.isEmpty() ? "—" : plain;
    }
}
