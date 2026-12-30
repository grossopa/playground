package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.jack.publicform.form.FormRequest;
import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.service.FormService;
import com.jack.publicform.service.SubmissionService;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ActuatorObservabilityHttpTest extends HttpTestSupport {

    @Autowired
    private FormService formService;
    @Autowired
    private SubmissionService submissionService;
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("DELETE FROM form_submission").update();
        jdbc.sql("DELETE FROM form_def").update();
        jdbc.sql("DELETE FROM audit_log").update();
    }

    @Test
    void healthProbesArePublicWithoutDetailsAndPrometheusNeedsAdmin() throws Exception {
        HttpResponse<String> health = get("/actuator/health");
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"").doesNotContain("components", "uploadStorage", "diskSpace");

        HttpResponse<String> liveness = get("/actuator/health/liveness");
        assertThat(liveness.statusCode()).isEqualTo(200);
        assertThat(liveness.body()).contains("\"UP\"");
        HttpResponse<String> readiness = get("/actuator/health/readiness");
        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).contains("\"UP\"");

        HttpResponse<String> anonymousMetrics = get("/actuator/prometheus");
        assertThat(anonymousMetrics.statusCode()).isIn(302, 303);
        assertThat(header(anonymousMetrics, "Location")).endsWith("/admin/login");

        // The anonymous probe above was saved as the post-login redirect target; start a clean
        // session so the standard login flow lands on /admin as usual.
        cookies.getCookieStore().removeAll();
        loginAsAdminOverHttp();
        FormDefinition draft = formService.create(new FormRequest("指标表单", "metrics-form", "", FormSettings.DEFAULT,
                new FormSchema(List.of(new FieldDef("name", FieldType.TEXT, "姓名", true, null, null, List.of(),
                        FieldConstraints.NONE)))), "test-admin", "iphash");
        FormDefinition form = formService.publish(draft.id(), "test-admin", "iphash");
        submissionService.submit(form, Map.of("name", "甲"), null, null);

        HttpResponse<String> metrics = get("/actuator/prometheus");
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains(
                "portal_submissions_accepted_total{form=\"metrics-form\"} 1.0",
                "portal_admin_login_total{result=\"success\"}",
                "jvm_memory_used_bytes",
                "http_server_requests_seconds_count");
    }

    @Test
    void requestIdIsEchoedOrGeneratedOnEveryResponse() throws Exception {
        HttpResponse<String> generated = get("/");
        String generatedId = header(generated, "X-Request-Id");
        assertThat(generated.statusCode()).isEqualTo(200);
        assertThat(generatedId).matches("[0-9a-f]{32}");

        HttpResponse<String> echoed = get("/", "X-Request-Id", "test-request-123");
        assertThat(header(echoed, "X-Request-Id")).isEqualTo("test-request-123");

        HttpResponse<String> rejectedIncoming = get("/", "X-Request-Id", "bad id!");
        String replaced = header(rejectedIncoming, "X-Request-Id");
        assertThat(replaced).isNotEqualTo("bad id!").matches("[0-9a-f]{32}");

        HttpResponse<String> redirect = get("/admin");
        assertThat(redirect.statusCode()).isIn(302, 303);
        assertThat(header(redirect, "X-Request-Id")).matches("[0-9a-f]{32}");
    }
}
