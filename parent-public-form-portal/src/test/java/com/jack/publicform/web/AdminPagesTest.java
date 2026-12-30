package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;

@SpringBootTest
@AutoConfigureMockMvc
class AdminPagesTest extends IntegrationTestSupport {

    private static final String XSS_TITLE = "<img src=x onerror=alert(1)> 反馈表";
    private static final String XSS_PAYLOAD = "<script>alert('x')</script>";
    private static final String FORMULA_PAYLOAD = "=SUM(A1:A1)";

    private static final String XSS_FORM_JSON = """
            {
              "title": "<img src=x onerror=alert(1)> 反馈表",
              "slug": "xss-test",
              "description": "用于安全测试的表单",
              "settings": {"submitButtonLabel": "提交", "successMessage": "感谢您的提交！"},
              "schema": {"fields": [
                {"key": "comment", "type": "TEXT", "label": "留言", "required": false,
                 "constraints": {"maxLength": 200}},
                {"key": "formula", "type": "TEXT", "label": "公式", "required": false,
                 "constraints": {"maxLength": 200}},
                {"key": "consent", "type": "CONSENT", "label": "我已知悉并同意"}
              ]}
            }
            """;

    private static int occurrences(String haystack, String needle) {
        int count = 0;
        int index = 0;
        while ((index = haystack.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private record PublishedForm(String id, String slug) {
    }

    private PublishedForm createPublishedViaApi(AdminClient admin) throws Exception {
        MvcResult created = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", XSS_FORM_JSON)))
                .andExpect(status().isCreated()).andReturn();
        String id = (String) parseMap(created).get("id");
        mockMvc.perform(asAdmin(admin, post("/api/admin/forms/" + id + "/publish")))
                .andExpect(status().isOk());
        return new PublishedForm(id, "xss-test");
    }

    @Test
    void adminPagesRenderWithEscapedUntrustedContent() throws Exception {
        AdminClient admin = loginAsAdmin();
        PublishedForm form = createPublishedViaApi(admin);

        // Form list escapes the stored title.
        MvcResult list = mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn();
        String listHtml = html(list);
        assertThat(listHtml).contains("&lt;img src=x onerror=alert(1)&gt; 反馈表", "/f/xss-test");
        assertThat(listHtml).doesNotContain(XSS_TITLE);

        // Builder page embeds the schema JSON HTML-escaped inside the data attribute.
        MvcResult edit = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + form.id() + "/edit")))
                .andExpect(status().isOk()).andReturn();
        String editHtml = html(edit);
        assertThat(editHtml).contains("id=\"builder\"", "data-form=", "/js/builder/main.js", "comment");
        assertThat(editHtml).contains("&lt;img src=x onerror=alert(1)&gt; 反馈表");
        assertThat(editHtml).doesNotContain(XSS_TITLE);
        assertThat(editHtml).doesNotContain("<script>alert");

        MvcResult fresh = mockMvc.perform(asAdmin(admin, get("/admin/forms/new")))
                .andExpect(status().isOk()).andReturn();
        String freshHtml = html(fresh);
        assertThat(freshHtml).contains("id=\"builder\"", "/js/builder/main.js",
                "&quot;id&quot;:null", "&quot;fields&quot;:[]");

        // A visitor submits script and formula payloads.
        PublicPage page = openPublicForm(form.slug());
        MvcResult submitted = mockMvc.perform(publicPost(form.slug(), page)
                        .param("f_comment", XSS_PAYLOAD)
                        .param("f_formula", FORMULA_PAYLOAD)
                        .param("f_consent", "1"))
                .andExpect(status().is3xxRedirection()).andReturn();
        String reference = referencedValue(submitted.getResponse().getRedirectedUrl());
        String submissionId = jdbc.sql("SELECT id FROM form_submission WHERE reference = :ref")
                .param("ref", reference).query(String.class).single();

        // Submissions list escapes the answer preview.
        MvcResult submissions = mockMvc.perform(
                        asAdmin(admin, get("/admin/forms/" + form.id() + "/submissions")))
                .andExpect(status().isOk()).andReturn();
        String submissionsHtml = html(submissions);
        assertThat(submissionsHtml).contains("共 1 条提交", "&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;", reference);
        assertThat(submissionsHtml).doesNotContain(XSS_PAYLOAD);

        // Submission detail escapes the full answer value and maps consent.
        MvcResult detail = mockMvc.perform(asAdmin(admin, get("/admin/submissions/" + submissionId)))
                .andExpect(status().isOk()).andReturn();
        String detailHtml = html(detail);
        assertThat(detailHtml).contains("提交详情", "&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;",
                "=SUM(A1:A1)", "已同意", "v2", "留言");
        assertThat(detailHtml).doesNotContain(XSS_PAYLOAD);

        // Dashboard and audit log render the same events.
        MvcResult dashboard = mockMvc.perform(asAdmin(admin, get("/admin")))
                .andExpect(status().isOk()).andReturn();
        String dashboardHtml = html(dashboard);
        assertThat(dashboardHtml).contains("仪表盘", "表单总数", "最近提交", "最近操作", reference,
                "&lt;img src=x onerror=alert(1)&gt; 反馈表");
        assertThat(dashboardHtml).doesNotContain(XSS_TITLE);

        MvcResult audit = mockMvc.perform(asAdmin(admin, get("/admin/audit")))
                .andExpect(status().isOk()).andReturn();
        String auditHtml = html(audit);
        assertThat(auditHtml).contains("审计日志", "FORM_CREATED", "FORM_PUBLISHED", "SUBMISSION_RECEIVED")
                .doesNotContain(XSS_TITLE);
    }

    @Test
    void csvExportIncludesBomAndNeutralizesFormulas() throws Exception {
        AdminClient admin = loginAsAdmin();
        PublishedForm form = createPublishedViaApi(admin);
        PublicPage page = openPublicForm(form.slug());
        mockMvc.perform(publicPost(form.slug(), page)
                        .param("f_comment", XSS_PAYLOAD)
                        .param("f_formula", FORMULA_PAYLOAD)
                        .param("f_consent", "1"))
                .andExpect(status().is3xxRedirection());

        MvcResult export = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + form.id() + "/export.csv")))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(export.getResponse().getContentType()).startsWith("text/csv");
        assertThat(export.getResponse().getHeader("Content-Disposition"))
                .matches("attachment; filename=\"submissions-xss-test-\\d{8}\\.csv\"");
        String body = html(export);
        assertThat(body).startsWith("\uFEFF");
        String[] lines = body.split("\r\n");
        assertThat(lines[0]).isEqualTo("\uFEFFreference,submitted_at,form_version,ip_hash,user_agent,留言,公式,我已知悉并同意");
        assertThat(lines).hasSize(2);
        assertThat(lines[1]).contains("," + XSS_PAYLOAD + ",'=SUM(A1:A1),已同意");
        assertThat(auditActions()).contains("SUBMISSIONS_EXPORTED");
        assertThat(auditDetails("SUBMISSIONS_EXPORTED")).containsExactly("slug=xss-test rows=1");
    }

    @Test
    void submissionsArePaginated() throws Exception {
        AdminClient admin = loginAsAdmin();
        FormDefinition form = createPublished("page-form", "分页测试",
                List.of(field("name", FieldType.TEXT, "姓名", true)));
        for (int i = 0; i < 25; i++) {
            submissionService.submit(form, Map.of("name", "用户" + i), "iphash", "UA");
        }

        MvcResult first = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + form.id() + "/submissions")))
                .andExpect(status().isOk()).andReturn();
        String firstHtml = html(first);
        assertThat(firstHtml).contains("共 25 条提交", "第 1 / 2 页");
        assertThat(occurrences(firstHtml, "/admin/submissions/")).isEqualTo(20);

        MvcResult second = mockMvc.perform(
                        asAdmin(admin, get("/admin/forms/" + form.id() + "/submissions").param("page", "2")))
                .andExpect(status().isOk()).andReturn();
        String secondHtml = html(second);
        assertThat(secondHtml).contains("第 2 / 2 页");
        assertThat(occurrences(secondHtml, "/admin/submissions/")).isEqualTo(5);

        MvcResult clamped = mockMvc.perform(
                        asAdmin(admin, get("/admin/forms/" + form.id() + "/submissions").param("page", "99")))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(clamped)).contains("第 2 / 2 页");

        MvcResult negative = mockMvc.perform(
                        asAdmin(admin, get("/admin/forms/" + form.id() + "/submissions").param("page", "-5")))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(negative)).contains("第 1 / 2 页");
    }

    @Test
    void emptyStatesAndMissingAdminPages() throws Exception {
        AdminClient admin = loginAsAdmin();

        MvcResult forms = mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(forms)).contains("还没有表单");

        MvcResult dashboard = mockMvc.perform(asAdmin(admin, get("/admin")))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(dashboard)).contains("表单总数", "暂无提交记录", "已发布 0 · 草稿 0 · 已关闭 0");

        mockMvc.perform(asAdmin(admin, get("/admin/forms/missing/edit"))).andExpect(status().isNotFound());
        mockMvc.perform(asAdmin(admin, get("/admin/forms/missing/submissions"))).andExpect(status().isNotFound());
        mockMvc.perform(asAdmin(admin, get("/admin/submissions/missing"))).andExpect(status().isNotFound());
        mockMvc.perform(asAdmin(admin, get("/admin/forms/missing/export.csv"))).andExpect(status().isNotFound());
    }

    @Test
    void exportAndAdminPagesRequireAuthentication() throws Exception {
        FormDefinition form = createPublished("guarded", "受保护表单",
                List.of(field("name", FieldType.TEXT, "姓名", true)));

        mockMvc.perform(get("/admin/forms/" + form.id() + "/export.csv"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/admin/forms/" + form.id() + "/submissions"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/admin/forms/" + form.id() + "/edit"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/admin/submissions/any"))
                .andExpect(status().is3xxRedirection());
    }
}
