package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;

@SpringBootTest
@AutoConfigureMockMvc
class PublicFormFlowTest extends IntegrationTestSupport {

    private static final String SLUG = "spring-event";
    private FormDefinition form;

    @BeforeEach
    void seedForm() {
        List<FieldDef> fields = List.of(
                new FieldDef("full_name", FieldType.TEXT, "姓名", true, "请输入姓名", "请与证件一致", List.of(),
                        new FieldConstraints(2, 40, null, null, null, null, null)),
                field("email", FieldType.EMAIL, "邮箱", true),
                field("phone", FieldType.PHONE, "手机号", false),
                new FieldDef("age", FieldType.NUMBER, "年龄", false, null, null, List.of(),
                        new FieldConstraints(null, null, null, "18", "120", null, null)),
                field("session", FieldType.SELECT, "场次", true, "上午场", "下午场"),
                field("workshop", FieldType.RADIO, "工作坊", true, "前端", "后端"),
                new FieldDef("topics", FieldType.CHECKBOX, "话题", false, null, null, List.of("安全", "性能", "架构"),
                        new FieldConstraints(null, null, null, null, null, 1, 2)),
                new FieldDef("arrive", FieldType.DATE, "到场日期", false, null, null, List.of(),
                        new FieldConstraints(null, null, null, "2026-12-01", "2026-12-31", null, null)),
                field("notes", FieldType.TEXTAREA, "备注", false),
                field("consent", FieldType.CONSENT, "我已阅读并同意", true));
        form = createPublished(SLUG, "春季活动报名", fields);
    }

    private MockHttpServletRequestBuilder validSubmission(PublicPage page) {
        return publicPost(SLUG, page)
                .param("f_full_name", "  张三  ")
                .param("f_email", "zhangsan@example.com")
                .param("f_phone", "13800138000")
                .param("f_age", "28.50")
                .param("f_session", "上午场")
                .param("f_workshop", "后端")
                .param("f_topics", "安全", "架构")
                .param("f_arrive", "2026-12-20")
                .param("f_notes", "第一行\n第二行")
                .param("f_consent", "1");
    }

    @Test
    void indexListsPublishedFormsOnly() throws Exception {
        createDraft("hidden-draft", "内部草稿表单", List.of(field("name", FieldType.TEXT, "姓名", true)));

        MvcResult index = mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn();
        String body = html(index);
        assertThat(body).contains("春季活动报名", "/f/" + SLUG, "10 个问题");
        assertThat(body).doesNotContain("内部草稿表单");
    }

    @Test
    void optionalFieldsMayBeLeftBlank() throws Exception {
        createPublished("minimal-form", "极简表单", List.of(
                field("name", FieldType.TEXT, "姓名", true),
                new FieldDef("email", FieldType.EMAIL, "邮箱", false, null, null, List.of(),
                        FieldConstraints.NONE),
                new FieldDef("age", FieldType.NUMBER, "年龄", false, null, null, List.of(),
                        new FieldConstraints(null, null, null, "18", "120", null, null)),
                new FieldDef("day", FieldType.DATE, "日期", false, null, null, List.of(),
                        new FieldConstraints(null, null, null, "2026-12-01", "2026-12-31", null, null)),
                new FieldDef("topics", FieldType.CHECKBOX, "话题", false, null, null, List.of("A", "B"),
                        new FieldConstraints(null, null, null, null, null, 0, 2)),
                field("notes", FieldType.TEXTAREA, "备注", false),
                field("consent", FieldType.CONSENT, "同意", true)));
        PublicPage page = openPublicForm("minimal-form");

        MvcResult result = mockMvc.perform(publicPost("minimal-form", page)
                        .param("f_name", "李四")
                        .param("f_consent", "1"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String reference = referencedValue(result.getResponse().getRedirectedUrl());
        assertThat(countRows("form_submission")).isEqualTo(1);
        Map<String, Object> data = parseMap(jdbc.sql("SELECT data_json FROM form_submission WHERE reference = :ref")
                .param("ref", reference).query(String.class).single());
        assertThat(data).containsEntry("name", "李四")
                .containsEntry("email", "").containsEntry("age", "").containsEntry("day", "")
                .containsEntry("topics", List.of()).containsEntry("notes", "").containsEntry("consent", "1");
    }

    @Test
    void formPageRendersAllFieldTypesAndHiddenFields() throws Exception {
        PublicPage page = openPublicForm(SLUG);
        String body = page.html();

        assertThat(body).contains(
                "春季活动报名", "请与证件一致",
                "<input type=\"hidden\" name=\"_ft\"",
                "name=\"_hp\"",
                "class=\"hp-field\"",
                "name=\"f_full_name\"",
                "type=\"email\"",
                "type=\"tel\"",
                "inputmode=\"decimal\"",
                "type=\"date\"",
                "min=\"2026-12-01\"",
                "max=\"2026-12-31\"",
                "name=\"f_session\"",
                "type=\"radio\"",
                "type=\"checkbox\"",
                "上午场",
                "我已阅读并同意",
                ">提交</button>");
        assertThat(page.formToken()).isNotBlank();
        assertThat(page.csrf()).isNotBlank();
        assertThat(page.csrfCookie().isHttpOnly()).isFalse();
    }

    @Test
    void validSubmissionIsNormalizedStoredAndAcknowledged() throws Exception {
        PublicPage page = openPublicForm(SLUG);

        MvcResult result = mockMvc.perform(validSubmission(page))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = result.getResponse().getRedirectedUrl();
        assertThat(location).matches(".*/f/" + SLUG + "/done\\?ref=[0-9A-Z]{10}$");
        String reference = referencedValue(location);

        assertThat(countRows("form_submission")).isEqualTo(1);
        Map<String, Object> row = jdbc.sql("SELECT reference, form_id, form_version, data_json, ip_hash, user_agent "
                        + "FROM form_submission WHERE reference = :ref")
                .param("ref", reference).query().singleRow();
        assertThat(row.get("FORM_ID")).isEqualTo(form.id());
        assertThat((Integer) row.get("FORM_VERSION")).isEqualTo(form.version());
        assertThat((String) row.get("IP_HASH")).hasSize(64).matches("[0-9a-f]+");
        assertThat((String) row.get("IP_HASH")).doesNotContain("127.0.0.1");

        Map<String, Object> data = parseMap((String) row.get("DATA_JSON"));
        assertThat(data)
                .containsEntry("full_name", "张三")
                .containsEntry("email", "zhangsan@example.com")
                .containsEntry("phone", "13800138000")
                .containsEntry("age", "28.5")
                .containsEntry("session", "上午场")
                .containsEntry("workshop", "后端")
                .containsEntry("topics", List.of("安全", "架构"))
                .containsEntry("arrive", "2026-12-20")
                .containsEntry("notes", "第一行\n第二行")
                .containsEntry("consent", "1");

        assertThat(auditActions()).contains("SUBMISSION_RECEIVED");
        assertThat(auditDetails("SUBMISSION_RECEIVED")).contains("ref=" + reference + " version=" + form.version());

        MvcResult done = mockMvc.perform(get("/f/" + SLUG + "/done").param("ref", reference))
                .andExpect(status().isOk())
                .andReturn();
        String doneHtml = html(done);
        assertThat(doneHtml).contains("提交成功", "感谢您的提交！", reference, "参考编号");
    }

    @Test
    void donePageHidesReferencesWithUnexpectedFormat() throws Exception {
        MvcResult done = mockMvc.perform(get("/f/" + SLUG + "/done").param("ref", "<script>alert(1)</script>"))
                .andExpect(status().isOk())
                .andReturn();
        String body = html(done);
        assertThat(body).contains("提交成功");
        assertThat(body).doesNotContain("ref-box").doesNotContain("alert(1)");
    }

    @Test
    void invalidSubmissionReturns422WithFieldErrorsAndPreservedInput() throws Exception {
        PublicPage page = openPublicForm(SLUG);

        MvcResult result = mockMvc.perform(publicPost(SLUG, page)
                        .param("f_email", "not-an-email")
                        .param("f_age", "17")
                        .param("f_session", "不存在的场次")
                        .param("f_workshop", "运维")
                        .param("f_topics", "安全", "性能", "架构")
                        .param("f_arrive", "2026-11-01")
                        .param("f_notes", "保留的备注内容"))
                .andExpect(status().is(422))
                .andReturn();

        String body = html(result);
        assertThat(body).contains(
                "请检查下方标记的字段后重新提交",
                "此项为必填项",
                "请输入有效的邮箱地址",
                "不能小于 18",
                "请选择有效的选项",
                "最多选择 2 项",
                "日期不能早于 2026-12-01",
                "请勾选同意",
                "value=\"not-an-email\"",
                "value=\"17\"",
                "value=\"2026-11-01\"",
                "保留的备注内容");
        assertThat(hiddenField(body, "_ft")).isEqualTo(page.formToken());
        assertThat(countRows("form_submission")).isZero();
    }

    @Test
    void unknownFormFieldIsRejectedAsFormLevelError() throws Exception {
        PublicPage page = openPublicForm(SLUG);

        MvcResult result = mockMvc.perform(validSubmission(page).param("f_rogue", "injected"))
                .andExpect(status().is(422))
                .andReturn();

        assertThat(html(result)).contains("提交包含未知字段，请刷新页面后重试");
        assertThat(countRows("form_submission")).isZero();
    }

    @Test
    void honeypotReturnsFakeSuccessWithoutStoringAnything() throws Exception {
        PublicPage page = openPublicForm(SLUG);

        MvcResult result = mockMvc.perform(validSubmission(page).param("_hp", "http://spam.example"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        assertThat(result.getResponse().getRedirectedUrl()).matches(".*/f/" + SLUG + "/done\\?ref=[0-9A-Z]{10}$");
        assertThat(countRows("form_submission")).isZero();
        assertThat(auditActions()).doesNotContain("SUBMISSION_RECEIVED");
    }

    @Test
    void missingOrTamperedTokenIsRejectedWithFreshToken() throws Exception {
        PublicPage page = openPublicForm(SLUG);

        MvcResult missing = mockMvc.perform(post("/f/" + SLUG)
                        .cookie(page.csrfCookie())
                        .param("_csrf", page.csrf())
                        .param("f_full_name", "张三")
                        .param("f_email", "zhangsan@example.com")
                        .param("f_session", "上午场")
                        .param("f_workshop", "后端")
                        .param("f_consent", "1"))
                .andExpect(status().is(400))
                .andReturn();
        String missingBody = html(missing);
        assertThat(missingBody).contains("表单校验失败，请刷新页面后重试", "value=\"张三\"");
        assertThat(hiddenField(missingBody, "_ft")).isNotBlank().isNotEqualTo(page.formToken());

        String token = page.formToken();
        String tampered = token.substring(0, token.length() - 1)
                + (token.endsWith("A") ? "B" : "A");
        MvcResult bad = mockMvc.perform(post("/f/" + SLUG)
                        .cookie(page.csrfCookie())
                        .param("_csrf", page.csrf())
                        .param("_ft", tampered)
                        .param("f_full_name", "张三")
                        .param("f_email", "zhangsan@example.com")
                        .param("f_session", "上午场")
                        .param("f_workshop", "后端")
                        .param("f_consent", "1"))
                .andExpect(status().is(400))
                .andReturn();
        assertThat(html(bad)).contains("表单校验失败，请刷新页面后重试");
        assertThat(countRows("form_submission")).isZero();
    }

    @Test
    void tokenFromAnotherFormIsRejected() throws Exception {
        FieldDef nameField = field("name", FieldType.TEXT, "姓名", true);
        createPublished("other-form", "其他表单", List.of(nameField));
        PublicPage other = openPublicForm("other-form");

        MvcResult result = mockMvc.perform(publicPost(SLUG, other)
                        .param("f_full_name", "张三")
                        .param("f_email", "zhangsan@example.com")
                        .param("f_session", "上午场")
                        .param("f_workshop", "后端")
                        .param("f_consent", "1"))
                .andExpect(status().is(400))
                .andReturn();

        assertThat(html(result)).contains("表单校验失败，请刷新页面后重试");
        assertThat(countRows("form_submission")).isZero();
    }

    @Test
    void closedFormShowsClosedPageAndRejectsPosts() throws Exception {
        formService.close(form.id(), "test-admin", "iphash");

        MvcResult page = mockMvc.perform(get("/f/" + SLUG)).andExpect(status().isOk()).andReturn();
        String body = html(page);
        assertThat(body).contains("已停止收集", "春季活动报名");
        assertThat(body).doesNotContain("name=\"_ft\"");

        CsrfPair anon = anonymousCsrf();
        MvcResult post42 = mockMvc.perform(post("/f/" + SLUG)
                        .cookie(anon.cookie())
                        .param("_csrf", anon.masked())
                        .param("f_full_name", "张三"))
                .andExpect(status().is(409))
                .andReturn();
        assertThat(html(post42)).contains("已停止收集");
        assertThat(countRows("form_submission")).isZero();
    }

    @Test
    void reopenAllowsSubmissionsAgain() throws Exception {
        formService.close(form.id(), "test-admin", "iphash");
        formService.reopen(form.id(), "test-admin", "iphash");

        PublicPage page = openPublicForm(SLUG);
        mockMvc.perform(validSubmission(page)).andExpect(status().is3xxRedirection());
        assertThat(countRows("form_submission")).isEqualTo(1);
    }

    @Test
    void draftAndUnknownFormsAreNotPubliclyReachable() throws Exception {
        FormDefinition draft = createDraft("draft-only", "草稿表单", List.of(field("name", FieldType.TEXT, "姓名", true)));
        CsrfPair anon = anonymousCsrf();

        mockMvc.perform(get("/f/draft-only")).andExpect(status().isNotFound());
        mockMvc.perform(get("/f/does-not-exist")).andExpect(status().isNotFound());
        mockMvc.perform(get("/f/" + SLUG + "/done").param("ref", "ABCDEFGHIJ")).andExpect(status().isOk());
        mockMvc.perform(post("/f/draft-only").cookie(anon.cookie()).param("_csrf", anon.masked())
                .param("f_name", "张三")).andExpect(status().isNotFound());
        mockMvc.perform(post("/f/does-not-exist").cookie(anon.cookie()).param("_csrf", anon.masked()))
                .andExpect(status().isNotFound());

        formService.delete(draft.id(), "test-admin", "iphash");
        mockMvc.perform(get("/f/" + SLUG + "/done")).andExpect(status().isOk());
    }
}
