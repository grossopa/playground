package com.jack.publicform.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import com.jack.publicform.form.FormTiming;
import com.jack.publicform.i18n.Messages;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.security.ClientInfo;
import com.jack.publicform.security.IpHasher;
import com.jack.publicform.service.AuditService;
import com.jack.publicform.service.CsvExporter;
import com.jack.publicform.service.FormService;
import com.jack.publicform.service.SubmissionService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Controller
public class AdminExportController {

    private final FormService forms;
    private final SubmissionService submissions;
    private final AuditService audit;
    private final IpHasher ipHasher;
    private final Messages messages;
    private final FormTiming timing;

    public AdminExportController(FormService forms, SubmissionService submissions, AuditService audit,
                                 IpHasher ipHasher, Messages messages, FormTiming timing) {
        this.forms = forms;
        this.submissions = submissions;
        this.audit = audit;
        this.ipHasher = ipHasher;
        this.messages = messages;
        this.timing = timing;
    }

    @GetMapping("/admin/forms/{id}/export.csv")
    public void export(@PathVariable String id, Authentication authentication,
                       HttpServletRequest request, HttpServletResponse response) throws IOException {
        FormDefinition form = forms.findById(id).orElseThrow(NotFoundException::new);
        List<FormSubmission> all = submissions.findAllByFormId(id);
        String csv = CsvExporter.build(form, all, messages.get("common.consented"));
        String date = timing.nowLocal().toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE);
        String filename = "submissions-" + form.slug() + "-" + date + ".csv";

        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = csv.getBytes(StandardCharsets.UTF_8);
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"");
        response.setContentLength(bom.length + body.length);
        response.getOutputStream().write(bom);
        response.getOutputStream().write(body);

        audit.record(authentication.getName(), "SUBMISSIONS_EXPORTED", "form", id,
                "slug=" + form.slug() + " rows=" + all.size(),
                ipHasher.hash(ClientInfo.ip(request)));
    }
}
