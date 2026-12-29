package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jack.publicform.form.FormRequest;
import com.jack.publicform.form.FormTiming;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormTheme;

import jakarta.servlet.http.Cookie;

@SpringBootTest
@AutoConfigureMockMvc
class FormTimeWindowFlowTest extends IntegrationTestSupport {

    @Autowired
    private FormTiming timing;

    private String inMinutes(long minutes) {
        return FormSettings.TIME_FORMAT.format(timing.nowLocal().plusMinutes(minutes));
    }

    private FormDefinition createWindowed(String slug, String title, String opensAt, String closesAt) {
        FormDefinition draft = formService.create(new FormRequest(title, slug, "时效测试",
                new FormSettings("提交", "感谢您的提交！", FormTheme.DEFAULT, opensAt, closesAt),
                new FormSchema(List.of(field("name", FieldType.TEXT, "姓名", true)))),
                "test-admin", "iphash");
        return formService.publish(draft.id(), "test-admin", "iphash");
    }

    private static Cookie lang(String value) {
        return new Cookie("lang", value);
    }

    @Test
    void notOpenFormIsUnavailableAndRejectsPosts() throws Exception {
        String opensAt = inMinutes(24 * 60);
        String closesAt = inMinutes(48 * 60);
        createWindowed("window-future", "未来开放的表单", opensAt, closesAt);
        String opensText = timing.format(opensAt);
        String closesText = timing.format(closesAt);
        String zone = timing.displayZone();

        MvcResult page = mockMvc.perform(get("/f/window-future")).andExpect(status().isOk()).andReturn();
        String body = html(page);
        assertThat(body).contains("<title>暂不可填写 · 未来开放的表单</title>", "尚未开放",
                "该表单尚未开放填写，将于 " + opensText + " 开放，请届时再来。",
                "以上时间均为服务器时间（" + zone + "）。", "查看其他表单");
        assertThat(body).doesNotContain("name=\"f_name\"", "name=\"_ft\"", "name=\"_csrf\"",
                "style=\"", "<script>");

        String portal = html(mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn());
        assertThat(portal).contains("status-pending", "未开放",
                "开放 " + opensText + " · 截止 " + closesText, "查看详情", "/f/window-future");
        assertThat(portal).doesNotContain("填写表单");

        Cookie csrf = cookie(page, "XSRF-TOKEN");
        MvcResult post = mockMvc.perform(post("/f/window-future")
                        .cookie(csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue())
                        .param("f_name", "张三"))
                .andExpect(status().isConflict()).andReturn();
        assertThat(html(post)).contains("尚未开放", opensText);
        assertThat(countRows("form_submission")).isZero();

        String en = html(mockMvc.perform(get("/f/window-future").cookie(lang("en")))
                .andExpect(status().isOk()).andReturn());
        assertThat(en).contains("<html lang=\"en\"", "<title>Not available · 未来开放的表单</title>",
                "Not open yet", "This form is not open for responses yet. It opens at " + opensText);
        String ja = html(mockMvc.perform(get("/f/window-future").cookie(lang("ja")))
                .andExpect(status().isOk()).andReturn());
        assertThat(ja).contains("<html lang=\"ja\"", "現在入力できません", "受付開始前");

        AdminClient admin = loginAsAdmin();
        String formsHtml = html(mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn());
        assertThat(formsHtml).contains(">已发布<", ">未开放<",
                "开放 " + opensText + " · 截止 " + closesText);
        String dashboard = html(mockMvc.perform(asAdmin(admin, get("/admin")))
                .andExpect(status().isOk()).andReturn());
        assertThat(dashboard).contains(">未开放<", "开放 " + opensText + " · 截止 " + closesText);
    }

    @Test
    void expiredFormBlocksEvenValidTokensAndHoneypot() throws Exception {
        FormDefinition form = createPublished("window-passed", "已过期的表单",
                List.of(field("name", FieldType.TEXT, "姓名", true)));
        PublicPage earlier = openPublicForm("window-passed");

        String closesAt = inMinutes(-30);
        FormDefinition updated = formService.update(form.id(), new FormRequest("已过期的表单", "window-passed",
                "时效测试", new FormSettings("提交", "感谢您的提交！", FormTheme.DEFAULT, null, closesAt),
                new FormSchema(List.of(field("name", FieldType.TEXT, "姓名", true)))),
                "test-admin", "iphash");
        assertThat(updated.version()).isEqualTo(form.version() + 1);
        String closesText = timing.format(closesAt);

        MvcResult page = mockMvc.perform(get("/f/window-passed")).andExpect(status().isOk()).andReturn();
        String body = html(page);
        assertThat(body).contains("<title>暂不可填写 · 已过期的表单</title>", "已截止",
                "该表单已于 " + closesText + " 截止，不再接受提交。感谢您的关注。");
        assertThat(body).doesNotContain("name=\"f_name\"", "name=\"_ft\"");

        MvcResult rejected = mockMvc.perform(publicPost("window-passed", earlier)
                        .param("f_name", "李四"))
                .andExpect(status().isConflict()).andReturn();
        assertThat(html(rejected)).contains("已截止", closesText);

        mockMvc.perform(publicPost("window-passed", earlier)
                        .param(PublicFormController.HP_FIELD, "bot")
                        .param("f_name", "李四"))
                .andExpect(status().isConflict());
        assertThat(countRows("form_submission")).isZero();

        String portal = html(mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn());
        assertThat(portal).contains("status-expired", "已截止", "截止 " + closesText, "查看详情");
        assertThat(portal).doesNotContain("填写表单");

        AdminClient admin = loginAsAdmin();
        String formsHtml = html(mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn());
        assertThat(formsHtml).contains(">已发布<", ">已截止<", "截止 " + closesText);
    }

    @Test
    void availableWindowedFormAcceptsSubmissionAndShowsSchedule() throws Exception {
        String opensAt = inMinutes(-60);
        String closesAt = inMinutes(60);
        createWindowed("window-open", "开放中的表单", opensAt, closesAt);
        String opensText = timing.format(opensAt);
        String closesText = timing.format(closesAt);

        String portal = html(mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn());
        assertThat(portal).contains(">开放中<", "开放 " + opensText + " · 截止 " + closesText, "填写表单");

        PublicPage page = openPublicForm("window-open");
        assertThat(page.html()).contains("name=\"f_name\"", "name=\"_ft\"", "data-theme=\"default\"");

        MvcResult submitted = mockMvc.perform(publicPost("window-open", page).param("f_name", "王五"))
                .andExpect(status().is3xxRedirection()).andReturn();
        String reference = referencedValue(submitted.getResponse().getRedirectedUrl());
        assertThat(reference).matches("[0-9A-Z]{10}");
        assertThat(countRows("form_submission")).isEqualTo(1);

        String done = html(mockMvc.perform(get("/f/window-open/done").param("ref", reference))
                .andExpect(status().isOk()).andReturn());
        assertThat(done).contains("提交成功", reference);

        AdminClient admin = loginAsAdmin();
        String formsHtml = html(mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn());
        assertThat(formsHtml).contains(">已发布<", ">开放中<",
                "开放 " + opensText + " · 截止 " + closesText);
    }

    @Test
    void singleBoundWindowsRenderPartialSchedule() throws Exception {
        String futureOpens = inMinutes(24 * 60);
        createWindowed("window-opens-only", "仅开放时间", futureOpens, null);
        String futureCloses = inMinutes(24 * 60);
        createWindowed("window-closes-only", "仅截止时间", null, futureCloses);

        String portal = html(mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn());
        assertThat(portal).contains("开放 " + timing.format(futureOpens) + " 起",
                "截止 " + timing.format(futureCloses), ">未开放<", ">开放中<");

        assertThat(html(mockMvc.perform(get("/f/window-opens-only")).andExpect(status().isOk()).andReturn()))
                .contains("尚未开放", timing.format(futureOpens));
        assertThat(html(mockMvc.perform(get("/f/window-closes-only")).andExpect(status().isOk()).andReturn()))
                .contains("name=\"f_name\"", "name=\"_ft\"");
    }

    @Test
    void builderEmbedsTimeInputsAndApiValidatesWindow() throws Exception {
        AdminClient admin = loginAsAdmin();
        String newPage = html(mockMvc.perform(asAdmin(admin, get("/admin/forms/new")))
                .andExpect(status().isOk()).andReturn());
        assertThat(newPage).contains(
                "id=\"meta-opens-at\"", "id=\"meta-closes-at\"", "type=\"datetime-local\"",
                "开放时间（可选）", "截止时间（可选）",
                "留空表示不限制；截止时间须晚于开放时间；按服务器时间（" + timing.displayZone() + "）计算");
        String newPageEn = html(mockMvc.perform(asAdmin(admin, get("/admin/forms/new").cookie(lang("en"))))
                .andExpect(status().isOk()).andReturn());
        assertThat(newPageEn).contains("Opens at (optional)", "Closes at (optional)", "Leave blank for no limit");

        String json = """
                {"title":"限时报名","slug":"timed-signup",
                 "settings":{"submitButtonLabel":"提交","successMessage":"好","theme":"OCEAN",
                   "opensAt":"2026-12-27T09:00","closesAt":"2026-12-31T18:00"},
                 "schema":{"fields":[{"key":"name","type":"TEXT","label":"姓名","required":true}]}}
                """;
        MvcResult created = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", json)))
                .andExpect(status().isCreated()).andReturn();
        String id = (String) parseMap(created).get("id");
        FormDefinition stored = formService.findById(id).orElseThrow();
        assertThat(stored.settings().opensAt()).isEqualTo("2026-12-27T09:00");
        assertThat(stored.settings().closesAt()).isEqualTo("2026-12-31T18:00");
        assertThat(stored.settings().theme()).isEqualTo(FormTheme.OCEAN);

        String edit = html(mockMvc.perform(asAdmin(admin, get("/admin/forms/" + id + "/edit")))
                .andExpect(status().isOk()).andReturn());
        assertThat(edit).contains(
                "&quot;opensAt&quot;:&quot;2026-12-27T09:00&quot;",
                "&quot;closesAt&quot;:&quot;2026-12-31T18:00&quot;",
                "id=\"meta-opens-at\"", "id=\"meta-closes-at\"");

        String badFormat = """
                {"title":"T","settings":{"opensAt":"2026/12/27 09:00","closesAt":"2026-12-27T25:00"},
                 "schema":{"fields":[{"key":"a","type":"TEXT","label":"A","required":true}]}}
                """;
        MvcResult badFormatRes = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", badFormat)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("表单配置校验失败"))
                .andReturn();
        @SuppressWarnings("unchecked")
        List<String> formatErrors = (List<String>) parseMap(badFormatRes).get("errors");
        assertThat(formatErrors).contains("开放时间格式无效，请使用 YYYY-MM-DD HH:mm",
                "截止时间格式无效，请使用 YYYY-MM-DD HH:mm");

        String reversed = """
                {"title":"T","settings":{"opensAt":"2026-12-31T18:00","closesAt":"2026-12-27T09:00"},
                 "schema":{"fields":[{"key":"a","type":"TEXT","label":"A","required":true}]}}
                """;
        MvcResult reversedRes = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", reversed)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("表单配置校验失败"))
                .andReturn();
        @SuppressWarnings("unchecked")
        List<String> rangeErrors = (List<String>) parseMap(reversedRes).get("errors");
        assertThat(rangeErrors).containsExactly("截止时间必须晚于开放时间");
        assertThat(countRows("form_def")).isEqualTo(1);
    }

    @Test
    void legacyFormWithoutWindowStaysAlwaysAvailable() throws Exception {
        jdbc.sql("""
                INSERT INTO form_def (id, slug, title, description, status, schema_json, settings_json,
                    version, created_by, created_at, updated_at, published_at)
                VALUES ('legacy-window', 'legacy-open', '旧表单', '', 'PUBLISHED',
                    '{"fields":[{"key":"name","type":"TEXT","label":"姓名","required":true}]}',
                    '{"submitButtonLabel":"提交","successMessage":"感谢您的提交！"}',
                    1, 'seed', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """).update();

        FormDefinition legacy = formService.findBySlug("legacy-open").orElseThrow();
        assertThat(legacy.settings().theme()).isEqualTo(FormTheme.DEFAULT);
        assertThat(legacy.settings().opensAt()).isNull();
        assertThat(legacy.settings().closesAt()).isNull();

        FormSettings parsed = JSON.readValue(
                "{\"submitButtonLabel\":\"提交\",\"successMessage\":\"好\"}", FormSettings.class);
        assertThat(parsed.opensAt()).isNull();
        assertThat(parsed.closesAt()).isNull();
        FormSettings explicitNulls = JSON.readValue(
                "{\"submitButtonLabel\":\"提交\",\"successMessage\":\"好\",\"opensAt\":null,\"closesAt\":null}",
                FormSettings.class);
        assertThat(explicitNulls).isEqualTo(parsed);

        assertThat(html(mockMvc.perform(get("/f/legacy-open")).andExpect(status().isOk()).andReturn()))
                .contains("name=\"f_name\"", "name=\"_ft\"");
        String portal = html(mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn());
        assertThat(portal).contains("填写表单", "/f/legacy-open")
                .doesNotContain("form-tile-badges", "form-tile-window", "status-pending", "status-expired");

        AdminClient admin = loginAsAdmin();
        String formsHtml = html(mockMvc.perform(asAdmin(admin, get("/admin/forms")))
                .andExpect(status().isOk()).andReturn());
        assertThat(formsHtml).contains(">已发布<").doesNotContain(">开放中<", ">未开放<", ">已截止<");
        String edit = html(mockMvc.perform(asAdmin(admin, get("/admin/forms/legacy-window/edit")))
                .andExpect(status().isOk()).andReturn());
        assertThat(edit).contains("&quot;opensAt&quot;:null,&quot;closesAt&quot;:null");
    }
}
