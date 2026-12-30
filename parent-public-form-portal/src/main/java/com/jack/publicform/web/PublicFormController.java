package com.jack.publicform.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.jack.publicform.form.FormTiming;
import com.jack.publicform.form.SubmissionValidator;
import com.jack.publicform.i18n.Messages;
import com.jack.publicform.i18n.PageI18n;
import com.jack.publicform.model.FormAvailability;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormStatus;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.security.AntiSpamService;
import com.jack.publicform.security.ClientInfo;
import com.jack.publicform.security.IpHasher;
import com.jack.publicform.service.FormService;
import com.jack.publicform.service.RandomCodes;
import com.jack.publicform.service.SubmissionService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Controller
public class PublicFormController {

    private static final Logger log = LoggerFactory.getLogger(PublicFormController.class);
    private static final Pattern REF_PATTERN = Pattern.compile("^[0-9A-Z]{10}$");

    public static final String HP_FIELD = "_hp";
    public static final String TOKEN_FIELD = "_ft";

    public record PortalForm(FormDefinition form, FormAvailability availability, String windowText) {
    }

    private final FormService forms;
    private final SubmissionService submissions;
    private final SubmissionValidator validator;
    private final AntiSpamService antiSpam;
    private final IpHasher ipHasher;
    private final Messages messages;
    private final FormTiming timing;
    private final PageI18n pageI18n;

    public PublicFormController(FormService forms, SubmissionService submissions,
                                SubmissionValidator validator, AntiSpamService antiSpam, IpHasher ipHasher,
                                Messages messages, FormTiming timing, PageI18n pageI18n) {
        this.forms = forms;
        this.submissions = submissions;
        this.validator = validator;
        this.antiSpam = antiSpam;
        this.ipHasher = ipHasher;
        this.messages = messages;
        this.timing = timing;
        this.pageI18n = pageI18n;
    }

    @GetMapping("/")
    public String index(Model model) {
        List<PortalForm> rows = forms.listPublished().stream()
                .map(form -> new PortalForm(form, timing.availability(form.settings()),
                        timing.windowText(form.settings())))
                .toList();
        model.addAttribute("forms", rows);
        return "index";
    }

    @GetMapping("/f/{slug}")
    public String show(@PathVariable String slug, Model model) {
        FormDefinition form = forms.findBySlug(slug).orElseThrow(NotFoundException::new);
        if (form.status() == FormStatus.DRAFT) {
            throw new NotFoundException();
        }
        if (form.status() == FormStatus.CLOSED) {
            model.addAttribute("form", form);
            return "form-closed";
        }
        FormAvailability availability = timing.availability(form.settings());
        if (availability != FormAvailability.AVAILABLE) {
            return renderUnavailable(model, form, availability);
        }
        renderForm(model, form, antiSpam.issueToken(form.id()), Map.of(), Map.of(), null);
        return "form";
    }

    @PostMapping("/f/{slug}")
    public String submit(@PathVariable String slug, HttpServletRequest request, HttpServletResponse response,
                         Model model, RedirectAttributes redirect) {
        FormDefinition form = forms.findBySlug(slug).orElseThrow(NotFoundException::new);
        if (form.status() == FormStatus.DRAFT) {
            throw new NotFoundException();
        }
        if (form.status() == FormStatus.CLOSED) {
            response.setStatus(409);
            model.addAttribute("form", form);
            return "form-closed";
        }
        FormAvailability availability = timing.availability(form.settings());
        if (availability != FormAvailability.AVAILABLE) {
            response.setStatus(409);
            return renderUnavailable(model, form, availability);
        }

        String ipHash = ipHasher.hash(ClientInfo.ip(request));

        String honeypot = request.getParameter(HP_FIELD);
        if (honeypot != null && !honeypot.isBlank()) {
            // Silently accept-looking success for bots; nothing is stored.
            log.info("Honeypot triggered form={} ipHash={}", form.slug(), ipHash);
            redirect.addAttribute("ref", RandomCodes.reference());
            return "redirect:/f/" + form.slug() + "/done";
        }

        SubmissionValidator.Result result = validator.validate(form.schema(), request.getParameterMap());
        String token = request.getParameter(TOKEN_FIELD);
        AntiSpamService.TokenStatus tokenStatus = antiSpam.verify(form.id(), token);

        switch (tokenStatus) {
            case INVALID -> {
                renderForm(model, form, antiSpam.issueToken(form.id()), result.rawValues(),
                        Map.of(), messages.get("publicForm.tokenInvalid"));
                response.setStatus(400);
                return "form";
            }
            case EXPIRED -> {
                renderForm(model, form, antiSpam.issueToken(form.id()), result.rawValues(),
                        Map.of(), messages.get("publicForm.tokenExpired"));
                response.setStatus(400);
                return "form";
            }
            case TOO_FAST -> {
                renderForm(model, form, token, result.rawValues(), Map.of(),
                        messages.get("publicForm.tooFast"));
                response.setStatus(422);
                return "form";
            }
            case OK -> {
                // continue below
            }
        }

        if (!result.valid()) {
            String formError = result.errors().get(SubmissionValidator.FORM_ERROR_KEY);
            Map<String, String> fieldErrors = new LinkedHashMap<>(result.errors());
            fieldErrors.remove(SubmissionValidator.FORM_ERROR_KEY);
            renderForm(model, form, token, result.rawValues(), fieldErrors, formError);
            response.setStatus(422);
            return "form";
        }

        FormSubmission saved = submissions.submit(form, result.data(), ipHash, request.getHeader("User-Agent"));
        log.info("Submission accepted form={} ref={} ipHash={}", form.slug(), saved.reference(), ipHash);
        redirect.addAttribute("ref", saved.reference());
        return "redirect:/f/" + form.slug() + "/done";
    }

    @GetMapping("/f/{slug}/done")
    public String done(@PathVariable String slug,
                       @RequestParam(name = "ref", required = false) String ref, Model model) {
        FormDefinition form = forms.findBySlug(slug).orElseThrow(NotFoundException::new);
        if (form.status() == FormStatus.DRAFT) {
            throw new NotFoundException();
        }
        model.addAttribute("form", form);
        model.addAttribute("reference", ref != null && REF_PATTERN.matcher(ref).matches() ? ref : null);
        model.addAttribute("layout", form.schema().effectiveLayout());
        model.addAttribute("stepped", form.schema().stepped());
        return "submitted";
    }

    private String renderUnavailable(Model model, FormDefinition form, FormAvailability availability) {
        model.addAttribute("form", form);
        model.addAttribute("availability", availability);
        model.addAttribute("statusLabel", messages.get(availability == FormAvailability.NOT_OPEN
                ? "availability.notOpen" : "availability.expired"));
        model.addAttribute("opensAtText", timing.format(form.settings().opensAt()));
        model.addAttribute("closesAtText", timing.format(form.settings().closesAt()));
        model.addAttribute("timeZoneLabel", timing.displayZone());
        return "form-unavailable";
    }

    private void renderForm(Model model, FormDefinition form, String token,
                            Map<String, Object> values, Map<String, String> errors,
                            String formError) {
        model.addAttribute("form", form);
        model.addAttribute("schema", form.schema());
        model.addAttribute("settings", form.settings());
        model.addAttribute("layout", form.schema().effectiveLayout());
        model.addAttribute("fieldMap", form.schema().fieldMap());
        model.addAttribute("formToken", token);
        model.addAttribute("values", values);
        model.addAttribute("errors", errors);
        model.addAttribute("formError", formError);
        model.addAttribute("stepped", form.schema().stepped());
        model.addAttribute("reviewLabel", messages.get("form.stepReview"));
        model.addAttribute("i18nJson", pageI18n.toJson(LocaleContextHolder.getLocale()));
    }
}
