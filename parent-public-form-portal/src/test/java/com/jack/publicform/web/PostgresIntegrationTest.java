package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.jack.publicform.form.FormRequest;
import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.FormStatus;
import com.jack.publicform.model.FormSubmission;
import com.jack.publicform.security.LoginThrottleService;
import com.jack.publicform.security.RateLimitService;
import com.jack.publicform.service.FormService;
import com.jack.publicform.service.RandomCodes;
import com.jack.publicform.service.SubmissionReferenceGenerator;
import com.jack.publicform.service.SubmissionService;

import tools.jackson.databind.json.JsonMapper;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PostgresIntegrationTest extends HttpTestSupport {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:15");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Queue<String> FORCED = new ConcurrentLinkedQueue<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class ReferenceOverride {
        @Bean
        @Primary
        SubmissionReferenceGenerator testReferenceGenerator() {
            return () -> {
                String forced = FORCED.poll();
                return forced != null ? forced : RandomCodes.reference();
            };
        }
    }

    @Autowired
    private SubmissionService submissionService;
    @Autowired
    private FormService formService;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private RateLimitService rateLimits;
    @Autowired
    private LoginThrottleService loginThrottle;

    @BeforeEach
    void cleanDatabase() {
        FORCED.clear();
        jdbc.sql("DELETE FROM form_submission").update();
        jdbc.sql("DELETE FROM form_def").update();
        jdbc.sql("DELETE FROM audit_log").update();
        rateLimits.reset();
        loginThrottle.clear();
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseJson(String json) {
        return JSON.readValue(json, Map.class);
    }

    private static FieldDef nameField() {
        return new FieldDef("name", FieldType.TEXT, "姓名", true, null, null, List.of(), FieldConstraints.NONE);
    }

    private HttpResponse<String> sendJson(String method, String path, String body, String csrf) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-XSRF-TOKEN", csrf)
                .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String loginAsAdmin() throws Exception {
        String token = loginAsAdminOverHttp();
        assertThat(get("/admin").body()).contains("仪表盘");
        return token;
    }

    @Test
    void flywayMigratedHttpLifecycleWorksOnPostgres() throws Exception {
        Long applied = jdbc.sql("SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE")
                .query(Long.class).single();
        assertThat(applied).isGreaterThanOrEqualTo(1L);

        String csrf = loginAsAdmin();

        String createJson = """
                {"title": "PostgreSQL 集成测试表单", "slug": "pg-it-form",
                 "description": "验证迁移与完整流程",
                 "settings": {"submitButtonLabel": "提交", "successMessage": "感谢提交"},
                 "schema": {"fields": [
                   {"key": "name", "type": "TEXT", "label": "姓名", "required": true,
                    "constraints": {"minLength": 2, "maxLength": 30}},
                   {"key": "email", "type": "EMAIL", "label": "邮箱", "required": false}
                 ]}}
                """;
        HttpResponse<String> created = sendJson("POST", "/api/admin/forms", createJson, csrf);
        assertThat(created.statusCode()).isEqualTo(201);
        Map<String, Object> createdBody = parseJson(created.body());
        String id = (String) createdBody.get("id");
        assertThat(createdBody.get("slug")).isEqualTo("pg-it-form");
        assertThat(createdBody.get("version")).isEqualTo(1);

        String updateJson = """
                {"title": "PostgreSQL 集成测试表单 v2", "slug": "pg-it-form",
                 "description": "更新后", "version": 1,
                 "settings": {"submitButtonLabel": "提交", "successMessage": "感谢提交"},
                 "schema": {"fields": [
                   {"key": "name", "type": "TEXT", "label": "姓名", "required": true},
                   {"key": "email", "type": "EMAIL", "label": "邮箱", "required": false},
                   {"key": "phone", "type": "PHONE", "label": "手机号", "required": false}
                 ]}}
                """;
        HttpResponse<String> updated = sendJson("PUT", "/api/admin/forms/" + id, updateJson, csrf);
        assertThat(updated.statusCode()).isEqualTo(200);
        assertThat(parseJson(updated.body()).get("version")).isEqualTo(2);

        HttpResponse<String> stale = sendJson("PUT", "/api/admin/forms/" + id, updateJson, csrf);
        assertThat(stale.statusCode()).isEqualTo(409);

        HttpResponse<String> published = sendJson("POST", "/api/admin/forms/" + id + "/publish", "", csrf);
        assertThat(published.statusCode()).isEqualTo(200);
        assertThat(parseJson(published.body()).get("status")).isEqualTo("PUBLISHED");

        HttpResponse<String> formPage = get("/f/pg-it-form");
        assertThat(formPage.statusCode()).isEqualTo(200);
        String formHtml = formPage.body();
        String formCsrf = hiddenField(formHtml, "_csrf");
        String formToken = hiddenField(formHtml, "_ft");
        HttpResponse<String> submit = post("/f/pg-it-form", "application/x-www-form-urlencoded",
                "_csrf=" + enc(formCsrf) + "&_ft=" + enc(formToken)
                        + "&f_name=" + enc("张三") + "&f_email=" + enc("zhangsan@example.com"));
        assertThat(submit.statusCode()).isIn(302, 303);
        String location = header(submit, "Location");
        Matcher matcher = Pattern.compile("/f/pg-it-form/done\\?ref=([0-9A-Z]{10})").matcher(location);
        assertThat(matcher.find()).as("redirect location %s", location).isTrue();
        String reference = matcher.group(1);

        HttpResponse<String> done = get("/f/pg-it-form/done?ref=" + reference);
        assertThat(done.statusCode()).isEqualTo(200);
        assertThat(done.body()).contains("提交成功", reference, "感谢提交");

        assertThat(jdbc.sql("SELECT COUNT(*) FROM form_submission").query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT reference FROM form_submission").query(String.class).single())
                .isEqualTo(reference);
        // v1 create -> v2 update -> v3 publish; the submission records the published version.
        assertThat(jdbc.sql("SELECT form_version FROM form_submission").query(Integer.class).single()).isEqualTo(3);
        String dataJson = jdbc.sql("SELECT data_json FROM form_submission").query(String.class).single();
        assertThat(parseJson(dataJson))
                .containsEntry("name", "张三")
                .containsEntry("email", "zhangsan@example.com");

        FormDefinition stored = formService.findById(id).orElseThrow();
        assertThat(stored.title()).isEqualTo("PostgreSQL 集成测试表单 v2");
        assertThat(stored.status()).isEqualTo(FormStatus.PUBLISHED);
        assertThat(stored.updatedAt()).isNotNull();
        assertThat(stored.publishedAt()).isNotNull();
        assertThat(formService.submissionCounts(List.of(id))).containsEntry(id, 1L);
        assertThat(formService.formStatusCounts()).containsEntry(FormStatus.PUBLISHED, 1L);
        assertThat(formService.countForms()).isEqualTo(1L);
        assertThat(formService.allSchemaJson()).hasSize(1);
        FormSubmission submission = submissionService.findByFormId(id, 10, 0).getFirst();
        assertThat(submission.reference()).isEqualTo(reference);
        assertThat(submission.submittedAt()).isNotNull();

        HttpResponse<String> csv = get("/admin/forms/" + id + "/export.csv");
        assertThat(csv.statusCode()).isEqualTo(200);
        assertThat(header(csv, "Content-Type")).startsWith("text/csv");
        assertThat(csv.body()).contains("张三", reference, "zhangsan@example.com");

        for (int i = 1; i <= 2; i++) {
            formService.create(new FormRequest("额外表单 " + i, "pg-extra-" + i, "", FormSettings.DEFAULT,
                    new FormSchema(List.of(nameField()))), "test-admin", "iphash");
        }
        assertThat(formService.countForms()).isEqualTo(3L);
        assertThat(formService.listPage(2, 0)).hasSize(2);
        assertThat(formService.listPage(2, 2)).hasSize(1);
        assertThat(formService.listRecent(5)).hasSize(3)
                .isSortedAccordingTo((a, b) -> b.updatedAt().compareTo(a.updatedAt()));
    }

    @Test
    void duplicateReferenceRetryWorksWithinSavepointOnPostgres() {
        FormDefinition draft = formService.create(new FormRequest("重试表单", "pg-retry", "",
                FormSettings.DEFAULT, new FormSchema(List.of(nameField()))), "test-admin", "iphash");
        FormDefinition form = formService.publish(draft.id(), "test-admin", "iphash");

        FORCED.add("AAAAAAAAAA");
        FormSubmission first = submissionService.submit(form, Map.of("name", "first"), null, null);
        assertThat(first.reference()).isEqualTo("AAAAAAAAAA");

        FORCED.add("AAAAAAAAAA");
        FORCED.add("BBBBBBBBBB");
        FormSubmission second = submissionService.submit(form, Map.of("name", "second"), null, null);
        assertThat(second.reference()).isEqualTo("BBBBBBBBBB");

        assertThat(jdbc.sql("SELECT COUNT(*) FROM form_submission").query(Long.class).single()).isEqualTo(2L);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM audit_log WHERE action = 'SUBMISSION_RECEIVED'")
                .query(Long.class).single()).isEqualTo(2L);
        assertThat(submissionService.findById(second.id()).orElseThrow().data()).containsEntry("name", "second");
    }
}
