package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSubmission;

import jakarta.servlet.http.Cookie;

@SpringBootTest
@AutoConfigureMockMvc
class I18nFlowTest extends IntegrationTestSupport {

    private static final Cookie EN = new Cookie("lang", "en");
    private static final Cookie JA = new Cookie("lang", "ja");

    private static String unescape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '&') {
                out.append(c);
                continue;
            }
            int semi = value.indexOf(';', i);
            assertThat(semi).as("entity terminator in " + value).isGreaterThan(i);
            String entity = value.substring(i + 1, semi);
            switch (entity) {
                case "quot" -> out.append('"');
                case "amp" -> out.append('&');
                case "lt" -> out.append('<');
                case "gt" -> out.append('>');
                case "#39", "#x27" -> out.append('\'');
                default -> throw new AssertionError("unexpected entity &" + entity + ";");
            }
            i = semi;
        }
        return out.toString();
    }

    private static String attribute(String html, String name) {
        Matcher m = Pattern.compile("\\b" + Pattern.quote(name) + "=\"([^\"]*)\"").matcher(html);
        assertThat(m.find()).as("attribute " + name).isTrue();
        return unescape(m.group(1));
    }

    private static Map<String, Object> i18nPayload(String html) {
        return parseMap(attribute(html, "data-i18n"));
    }

    private static String anchorTag(String html, String lang) {
        Matcher m = Pattern.compile("<a\\b[^>]*>").matcher(html);
        List<String> matches = new ArrayList<>();
        while (m.find()) {
            String tag = m.group();
            if (tag.contains("href=\"?lang=" + lang)) {
                matches.add(tag);
            }
        }
        assertThat(matches).as("anchor for lang=" + lang).isNotEmpty();
        return matches.get(0);
    }

    @Test
    void defaultLocaleIsChineseAndSwitchParamSetsCookie() throws Exception {
        MvcResult home = mockMvc.perform(get("/").header("Accept-Language", "en-US,en;q=0.9,ja;q=0.8"))
                .andExpect(status().isOk()).andReturn();
        String zh = html(home);
        assertThat(zh).contains("<html lang=\"zh-CN\"", "公开表单门户", "全部表单", "<h1>公开表单</h1>",
                "href=\"?lang=zh\"", "href=\"?lang=en\"", "href=\"?lang=ja\"", ">中文</a>", ">English</a>", ">日本語</a>");
        assertThat(zh).doesNotContain("Public Forms");
        assertThat(home.getResponse().getCookie("lang")).isNull();
        assertThat(anchorTag(zh, "zh")).contains("class=\"active\"");
        assertThat(anchorTag(zh, "en")).doesNotContain("active");

        MvcResult unsupported = mockMvc.perform(get("/").param("lang", "fr")).andExpect(status().isOk()).andReturn();
        assertThat(html(unsupported)).contains("<html lang=\"zh-CN\"", "公开表单");
        assertThat(unsupported.getResponse().getCookie("lang")).isNull();

        // An explicit supported switch changes the current response immediately and persists a cookie.
        MvcResult en = mockMvc.perform(get("/").param("lang", "en").header("Accept-Language", "zh-CN"))
                .andExpect(status().isOk()).andReturn();
        String enHtml = html(en);
        assertThat(enHtml).contains("<html lang=\"en\"", "<h1>Public Forms</h1>", "All forms", "Language",
                "aria-label=\"Language\"", "Public Form Portal · Collect every response securely");
        assertThat(enHtml).doesNotContain("公开表单", "全部表单");
        assertThat(anchorTag(enHtml, "en")).contains("class=\"active\"");
        String setCookie = en.getResponse().getHeaders("Set-Cookie").stream()
                .filter(c -> c.startsWith("lang=")).findFirst().orElseThrow();
        assertThat(setCookie).startsWith("lang=en;").contains("Path=/").contains("Max-Age=31536000")
                .contains("HttpOnly").contains("SameSite=Lax").doesNotContain("Secure");

        MvcResult ja = mockMvc.perform(get("/").param("lang", "ja")).andExpect(status().isOk()).andReturn();
        String jaHtml = html(ja);
        assertThat(jaHtml).contains("<html lang=\"ja\"", "<h1>公開フォーム</h1>", "すべてのフォーム", "言語");
        assertThat(jaHtml).doesNotContain("公开表单");
        assertThat(ja.getResponse().getHeaders("Set-Cookie")).anyMatch(c -> c.startsWith("lang=ja;"));
        assertThat(anchorTag(jaHtml, "ja")).contains("class=\"active\"");
    }

    @Test
    void englishPublicPagesTranslateChromeAndKeepAuthoredContent() throws Exception {
        FormDefinition form = createPublished("i18n-en", "活动报名表", List.of(
                field("name", FieldType.TEXT, "姓名", true),
                field("topic", FieldType.SELECT, "主题", true, "选项甲", "选项乙")));

        MvcResult portal = mockMvc.perform(get("/").cookie(EN)).andExpect(status().isOk()).andReturn();
        String portalHtml = html(portal);
        assertThat(portalHtml).contains("<html lang=\"en\"", "<h1>Public Forms</h1>", "Fill in", "Questions: 2",
                "活动报名表", "Public Form Portal");
        assertThat(portalHtml).doesNotContain("填写表单", "个问题");

        MvcResult page = mockMvc.perform(get("/f/i18n-en").cookie(EN)).andExpect(status().isOk()).andReturn();
        String pageHtml = html(page);
        assertThat(pageHtml).contains("<html lang=\"en\"", "Do not fill in this field", "Please select",
                "Please provide only the information required to complete this form.",
                "活动报名表", "姓名", "主题", "选项甲", "选项乙", ">提交</button>");
        assertThat(pageHtml).doesNotContain("请勿填写此字段", "请选择", "请只填写");

        // Done page: chrome translated, authored form content preserved, language switch keeps ref.
        MvcResult done = mockMvc.perform(get("/f/i18n-en/done").param("ref", "ABCDEFGHJK").cookie(EN))
                .andExpect(status().isOk()).andReturn();
        String doneHtml = html(done);
        assertThat(doneHtml).contains("<html lang=\"en\"", "Submission received", "Reference number", "ABCDEFGHJK",
                "Please keep this reference number for future inquiries.", "Back to form list",
                "活动报名表", "感谢您的提交！");
        assertThat(doneHtml).doesNotContain("提交成功");
        assertThat(anchorTag(doneHtml, "en")).contains("ref=ABCDEFGHJK").contains("class=\"active\"");

        formService.close(form.id(), "test-admin", "iphash");
        MvcResult closed = mockMvc.perform(get("/f/i18n-en").cookie(EN)).andExpect(status().isOk()).andReturn();
        String closedHtml = html(closed);
        assertThat(closedHtml).contains("<html lang=\"en\"", "Closed",
                "This form is no longer accepting responses. Thank you for your interest.",
                "View other forms", "活动报名表");
        assertThat(closedHtml).doesNotContain("已停止收集", "查看其他表单");
    }

    @Test
    void japaneseChromeAndValidationErrorsFollowLanguageCookie() throws Exception {
        createPublished("i18n-ja", "参加申込", List.of(
                new FieldDef("name", FieldType.TEXT, "氏名", true, null, null, List.of(),
                        new FieldConstraints(2, 20, null, null, null, null, null)),
                new FieldDef("email", FieldType.EMAIL, "メール", true, null, null, List.of(),
                        FieldConstraints.NONE)));

        // ?lang=ja switches the form page itself in the same response and sets the cookie.
        MvcResult page = mockMvc.perform(get("/f/i18n-ja").param("lang", "ja"))
                .andExpect(status().isOk()).andReturn();
        String pageHtml = html(page);
        assertThat(page.getResponse().getHeaders("Set-Cookie")).anyMatch(c -> c.startsWith("lang=ja;"));
        assertThat(pageHtml).contains("<html lang=\"ja\"", "この項目には入力しないでください",
                "このフォームの入力に必要な情報のみを入力してください。",
                "参加申込", "氏名", "メール", ">提交</button>", "?lang=ja");
        assertThat(pageHtml).doesNotContain("请勿填写此字段", "请只填写");
        assertThat(anchorTag(pageHtml, "ja")).contains("class=\"active\"");

        Cookie csrfCookie = cookie(page, "XSRF-TOKEN");
        String csrf = hiddenField(pageHtml, "_csrf");
        String token = hiddenField(pageHtml, "_ft");

        MvcResult invalid = mockMvc.perform(post("/f/i18n-ja")
                        .cookie(csrfCookie, JA)
                        .param("_csrf", csrf).param("_ft", token)
                        .param("f_name", "a").param("f_email", "not-an-email"))
                .andExpect(status().is(422)).andReturn();
        String invalidHtml = html(invalid);
        assertThat(invalidHtml).contains("<html lang=\"ja\"",
                "下記のマークされた項目を確認して、もう一度送信してください。",
                "2 文字以上で入力してください", "有効なメールアドレスを入力してください",
                "value=\"a\"", "value=\"not-an-email\"");
        assertThat(invalidHtml).doesNotContain("至少需要", "请输入有效的邮箱地址", "请检查下方标记的字段");

        MvcResult missing = mockMvc.perform(post("/f/i18n-ja")
                        .cookie(csrfCookie, JA)
                        .param("_csrf", csrf).param("_ft", token))
                .andExpect(status().is(422)).andReturn();
        assertThat(html(missing)).contains("<html lang=\"ja\"", "この項目は必須です");

        MvcResult badToken = mockMvc.perform(post("/f/i18n-ja")
                        .cookie(csrfCookie, JA)
                        .param("_csrf", csrf).param("_ft", "invalid-token")
                        .param("f_name", "山田").param("f_email", "yamada@example.com"))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(html(badToken)).contains("<html lang=\"ja\"",
                "フォームの検証に失敗しました。ページを更新してもう一度お試しください");
    }

    @Test
    void adminPagesFollowLanguageCookie() throws Exception {
        MvcResult loginEn = mockMvc.perform(get("/admin/login").cookie(EN)).andExpect(status().isOk()).andReturn();
        String loginHtml = html(loginEn);
        assertThat(loginHtml).contains("<html lang=\"en\"", "<title>Admin login</title>", "Public Form Portal Admin",
                "Username", "Password", "Log in", "Back to public portal", "?lang=en");
        assertThat(loginHtml).doesNotContain("管理员登录", "用户名", "返回公开门户");

        MvcResult loginJa = mockMvc.perform(get("/admin/login").cookie(JA)).andExpect(status().isOk()).andReturn();
        assertThat(html(loginJa)).contains("<html lang=\"ja\"", "管理者ログイン", "ユーザー名", "パスワード",
                "ログイン", "公開ポータルに戻る");

        AdminClient admin = loginAsAdmin();

        MvcResult dashboard = mockMvc.perform(asAdmin(admin, get("/admin").cookie(EN)))
                .andExpect(status().isOk()).andReturn();
        String dash = html(dashboard);
        assertThat(dash).contains("<html lang=\"en\"", "<title>Dashboard · Form Admin</title>", "<h1>Dashboard</h1>",
                "Total forms", "Published 0 · Draft 0 · Closed 0", "Total submissions",
                "Submissions in last 7 days", "Recent submissions", "No submissions yet",
                "Recent activity", "Forms overview", "No forms yet", "New form");
        assertThat(dash).doesNotContain("仪表盘", "表单总数", "暂无提交记录");

        MvcResult dashboardJa = mockMvc.perform(asAdmin(admin, get("/admin").cookie(JA)))
                .andExpect(status().isOk()).andReturn();
        assertThat(html(dashboardJa)).contains("<html lang=\"ja\"", "ダッシュボード", "フォーム総数",
                "送信はまだありません", "フォームはまだありません");

        MvcResult forms = mockMvc.perform(asAdmin(admin, get("/admin/forms").cookie(EN)))
                .andExpect(status().isOk()).andReturn();
        String formsHtml = html(forms);
        assertThat(formsHtml).contains("<html lang=\"en\"", "<title>Forms · Form Admin</title>",
                "Create, edit, publish and close forms", "No forms yet", "New form");
        assertThat(formsHtml).doesNotContain("还没有表单", "新建表单");
        Map<String, Object> formsI18n = i18nPayload(formsHtml);
        assertThat(formsI18n)
                .containsEntry("requestFailed", "Request failed (HTTP {0})")
                .containsEntry("confirmDeleteDraft", "Delete draft \"{0}\"? This cannot be undone.")
                .containsEntry("confirmPublish",
                        "After publishing \"{0}\", anyone with the public link can fill it in. Publish now?")
                .containsEntry("confirmClose",
                        "After closing \"{0}\", the public page will no longer accept new submissions. Continue?")
                .containsEntry("fieldType.CHECKBOX", "Multiple choice");

        MvcResult builder = mockMvc.perform(asAdmin(admin, get("/admin/forms/new").cookie(EN)))
                .andExpect(status().isOk()).andReturn();
        String builderHtml = html(builder);
        assertThat(builderHtml).contains("<html lang=\"en\"", "<title>Edit form · Form Admin</title>",
                "Basic information", "Form title", "URL path", "Submit button label", "Success message",
                "Form structure", "Add field", "Field &amp; element settings", "No fields or layout elements yet",
                "Live preview", "Desktop", "Mobile", "e.g. Event registration");
        assertThat(builderHtml).doesNotContain("新建表单", "基本信息", "添加字段");
        assertThat(builderHtml).contains("<option value=\"TEXT\">Single-line text</option>",
                "<option value=\"SELECT\">Dropdown</option>",
                "<option value=\"CONSENT\">Consent checkbox</option>");
        Map<String, Object> formData = parseMap(attribute(builderHtml, "data-form"));
        @SuppressWarnings("unchecked")
        Map<String, Object> settings = (Map<String, Object>) formData.get("settings");
        assertThat(settings).containsEntry("submitButtonLabel", "Submit")
                .containsEntry("successMessage", "Thank you for your submission!");
        Map<String, Object> builderI18n = i18nPayload(builderHtml);
        assertThat(builderI18n)
                .containsEntry("headingNew", "New form")
                .containsEntry("headingEdit", "Edit form")
                .containsEntry("fieldCount", "Fields: {0}")
                .containsEntry("saved", "Saved")
                .containsEntry("status.published", "Published")
                .containsEntry("defaultOption1", "Option 1")
                .containsEntry("defaultSubmitLabel", "Submit")
                .containsEntry("confirmDeleteField", "Delete field \"{0}\"?");

        MvcResult audit = mockMvc.perform(asAdmin(admin, get("/admin/audit").cookie(EN)))
                .andExpect(status().isOk()).andReturn();
        String auditHtml = html(audit);
        assertThat(auditHtml).contains("<html lang=\"en\"", "<title>Audit log · Form Admin</title>",
                "<h1>Audit log</h1>", "Latest 200 admin and submission events, newest first",
                "Time", "Actor", "Action", "Target", "Details", "IP hash", "LOGIN_SUCCESS");
        assertThat(auditHtml).doesNotContain("审计日志", "操作者", "动作", "对象");

        MvcResult auditJa = mockMvc.perform(asAdmin(admin, get("/admin/audit").cookie(JA)))
                .andExpect(status().isOk()).andReturn();
        String auditJaHtml = html(auditJa);
        assertThat(auditJaHtml).contains("<html lang=\"ja\"", "<title>監査ログ · フォーム管理</title>", "<h1>監査ログ</h1>",
                "直近 200 件の管理・送信イベント（新しい順）", "日時", "操作者", "アクション", "対象", "詳細",
                "IP ハッシュ", "LOGIN_SUCCESS");
        assertThat(auditJaHtml).doesNotContain("审计日志", "动作", "详情");
    }

    @Test
    void adminSubmissionsDetailAndCsvFollowLanguageCookie() throws Exception {
        AdminClient admin = loginAsAdmin();
        FormDefinition form = createPublished("i18n-data", "活动报名表", List.of(
                field("name", FieldType.TEXT, "姓名", true),
                field("topics", FieldType.CHECKBOX, "兴趣", false, "阅读", "旅行"),
                field("consent", FieldType.CONSENT, "我同意", false)));
        FormSubmission submission = submissionService.submit(form,
                Map.of("name", "Alice", "topics", List.of("阅读", "旅行"), "consent", "1"),
                "iphash-1234567890", "UA-Test");

        MvcResult list = mockMvc.perform(
                        asAdmin(admin, get("/admin/forms/" + form.id() + "/submissions").cookie(EN)))
                .andExpect(status().isOk()).andReturn();
        String listHtml = html(list);
        assertThat(listHtml).contains("<html lang=\"en\"", "Collected data", "Submissions: 1", "Back to list",
                "Edit form", "Export CSV", "Reference", "Submitted at", "Summary", "View details",
                submission.reference(), "Alice", "阅读,旅行", "Agreed", "活动报名表");
        assertThat(listHtml).doesNotContain("共 1 条提交", "已同意");

        MvcResult detail = mockMvc.perform(
                        asAdmin(admin, get("/admin/submissions/" + submission.id()).cookie(EN)))
                .andExpect(status().isOk()).andReturn();
        String detailHtml = html(detail);
        assertThat(detailHtml).contains("<html lang=\"en\"", "Submission details", "Answers", "Field", "Answer",
                "Submission info", "Reference number", "Form version", "Submitted at", "Source IP (hashed)",
                submission.reference(), "Alice", "阅读,旅行", "Agreed");
        assertThat(detailHtml).doesNotContain("提交详情", "已同意");

        MvcResult detailJa = mockMvc.perform(
                        asAdmin(admin, get("/admin/submissions/" + submission.id()).cookie(JA)))
                .andExpect(status().isOk()).andReturn();
        String detailJaHtml = html(detailJa);
        assertThat(detailJaHtml).contains("<html lang=\"ja\"", "送信の詳細", "回答内容", "送信情報",
                "参照番号", "同意済み", "阅读、旅行");
        assertThat(detailJaHtml).doesNotContain("提交详情", "已同意");

        MvcResult csvZh = mockMvc.perform(asAdmin(admin, get("/admin/forms/" + form.id() + "/export.csv")))
                .andExpect(status().isOk()).andReturn();
        String[] zhLines = html(csvZh).split("\r\n");
        assertThat(zhLines[0]).isEqualTo("\uFEFFreference,submitted_at,form_version,ip_hash,user_agent,姓名,兴趣,我同意");
        assertThat(zhLines[1]).contains(",Alice,阅读; 旅行,已同意");

        MvcResult csvEn = mockMvc.perform(
                        asAdmin(admin, get("/admin/forms/" + form.id() + "/export.csv").cookie(EN)))
                .andExpect(status().isOk()).andReturn();
        String[] enLines = html(csvEn).split("\r\n");
        assertThat(enLines[0]).isEqualTo("\uFEFFreference,submitted_at,form_version,ip_hash,user_agent,姓名,兴趣,我同意");
        assertThat(enLines[1]).contains(",Alice,阅读; 旅行,Agreed").doesNotContain("已同意");

        MvcResult csvJa = mockMvc.perform(
                        asAdmin(admin, get("/admin/forms/" + form.id() + "/export.csv").cookie(JA)))
                .andExpect(status().isOk()).andReturn();
        String[] jaLines = html(csvJa).split("\r\n");
        assertThat(jaLines[1]).contains(",Alice,阅读; 旅行,同意済み");
    }

    @Test
    void apiErrorsAndLocalizedSchemaDefaultsFollowLanguageCookie() throws Exception {
        MvcResult anonymousEn = mockMvc.perform(get("/api/admin/forms").cookie(EN).header("Accept", "application/json"))
                .andExpect(status().isUnauthorized()).andReturn();
        assertThat(parseMap(anonymousEn)).containsEntry("message", "Not logged in or session expired");
        MvcResult anonymousJa = mockMvc.perform(get("/api/admin/forms").cookie(JA).header("Accept", "application/json"))
                .andExpect(status().isUnauthorized()).andReturn();
        assertThat(parseMap(anonymousJa)).containsEntry("message", "未ログインまたはセッションの有効期限切れです");

        AdminClient admin = loginAsAdmin();

        String defaultsBody = """
                {"title":"Localized Defaults","slug":"localized-defaults","schema":{"fields":[
                  {"key":"name","type":"TEXT","label":"Name","required":true}]}}
                """;
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", defaultsBody).cookie(EN)))
                .andExpect(status().isCreated());
        FormDefinition enDefaults = formService.findBySlug("localized-defaults").orElseThrow();
        assertThat(enDefaults.settings().submitButtonLabel()).isEqualTo("Submit");
        assertThat(enDefaults.settings().successMessage()).isEqualTo("Thank you for your submission!");

        String zhDefaultsBody = defaultsBody.replace("Localized Defaults", "中文默认")
                .replace("localized-defaults", "zh-defaults");
        mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", zhDefaultsBody)))
                .andExpect(status().isCreated());
        FormDefinition zhDefaults = formService.findBySlug("zh-defaults").orElseThrow();
        assertThat(zhDefaults.settings().submitButtonLabel()).isEqualTo("提交");
        assertThat(zhDefaults.settings().successMessage()).isEqualTo("感谢您的提交！");

        MvcResult schemaEn = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms",
                        "{\"title\":\"\",\"schema\":{\"fields\":[]}}").cookie(EN)))
                .andExpect(status().isBadRequest()).andReturn();
        @SuppressWarnings("unchecked")
        Map<String, Object> schemaEnBody = parseMap(schemaEn);
        assertThat(schemaEnBody).containsEntry("message", "Form definition validation failed");
        assertThat((List<String>) schemaEnBody.get("errors"))
                .contains("Form title must not be empty", "At least 1 field is required");

        MvcResult schemaJa = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms",
                        "{\"title\":\"\",\"schema\":{\"fields\":[]}}").cookie(JA)))
                .andExpect(status().isBadRequest()).andReturn();
        @SuppressWarnings("unchecked")
        Map<String, Object> schemaJaBody = parseMap(schemaJa);
        assertThat(schemaJaBody).containsEntry("message", "フォーム設定の検証に失敗しました");
        assertThat((List<String>) schemaJaBody.get("errors"))
                .contains("フォームタイトルは必須です", "項目を 1 つ以上設定してください");

        MvcResult slugTaken = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms",
                        defaultsBody.replace("localized-defaults", "zh-defaults")).cookie(EN)))
                .andExpect(status().isConflict()).andReturn();
        assertThat(parseMap(slugTaken)).containsEntry("message", "The URL path is already in use");
        MvcResult missing = mockMvc.perform(asAdmin(admin, post("/api/admin/forms/missing-id/publish").cookie(EN)))
                .andExpect(status().isNotFound()).andReturn();
        assertThat(parseMap(missing)).containsEntry("message", "Form not found");

        MvcResult malformed = mockMvc.perform(asAdmin(admin, jsonPost("/api/admin/forms", "{not json").cookie(EN)))
                .andExpect(status().isBadRequest()).andReturn();
        assertThat(parseMap(malformed)).containsEntry("message", "Malformed request body");
        MvcResult mediaType = mockMvc.perform(asAdmin(admin, post("/api/admin/forms")
                        .contentType(MediaType.TEXT_PLAIN).content("{}").cookie(EN)))
                .andExpect(status().isUnsupportedMediaType()).andReturn();
        assertThat(parseMap(mediaType))
                .containsEntry("message", "Only application/json request bodies are supported");
        MvcResult csrf = mockMvc.perform(post("/api/admin/forms").session(admin.session())
                        .cookie(admin.csrfCookie(), EN)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden()).andReturn();
        assertThat(parseMap(csrf)).containsEntry("message", "CSRF validation failed");
    }
}
