package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Exercises the real servlet container (random port) rather than MockMvc so that
 * filter registration, error-page dispatch and security headers are verified end to end.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityHardeningHttpTest extends HttpTestSupport {

    @Test
    void securityHeadersArePresentOnDynamicPagesAndStaticAssets() throws Exception {
        HttpResponse<String> index = get("/");
        assertThat(index.statusCode()).isEqualTo(200);
        String csp = header(index, "Content-Security-Policy");
        assertThat(csp).contains("default-src 'self'", "script-src 'self'", "style-src 'self'", "img-src 'self';",
                "frame-ancestors 'none'", "base-uri 'self'", "object-src 'none'", "form-action 'self'")
                .doesNotContain("data:", "unsafe-inline");
        assertThat(header(index, "X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(header(index, "X-Frame-Options")).isEqualTo("DENY");
        assertThat(header(index, "Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(header(index, "Permissions-Policy")).contains("camera=()", "microphone=()", "geolocation=()");
        // HSTS is disabled outside the prod profile.
        assertThat(header(index, "Strict-Transport-Security")).isNull();
        assertThat(index.body()).contains("公开表单");

        HttpResponse<String> css = get("/css/app.css");
        assertThat(css.statusCode()).isEqualTo(200);
        assertThat(header(css, "Content-Type")).contains("text/css");
        assertThat(header(css, "Content-Security-Policy")).contains("default-src 'self'");

        HttpResponse<String> portalJs = get("/js/portal.js");
        assertThat(portalJs.statusCode()).isEqualTo(200);
        assertThat(portalJs.body()).contains("window.Portal");

        HttpResponse<String> js = get("/js/builder/main.js");
        assertThat(js.statusCode()).isEqualTo(200);
        assertThat(js.body()).contains("builder");

        HttpResponse<String> robots = get("/robots.txt");
        assertThat(robots.statusCode()).isEqualTo(200);
        assertThat(robots.body()).contains("Disallow: /admin");
    }

    @Test
    void browserAndApiErrorsUseTheRightRepresentation() throws Exception {
        HttpResponse<String> notFound = get("/f/does-not-exist", "Accept", "text/html");
        assertThat(notFound.statusCode()).isEqualTo(404);
        assertThat(header(notFound, "Content-Type")).startsWith("text/html");
        assertThat(header(notFound, "Content-Security-Policy")).contains("default-src 'self'");
        assertThat(notFound.body()).contains("页面不存在", "返回首页").doesNotContain("Exception");

        HttpResponse<String> csrfFail = post("/admin/login", "application/x-www-form-urlencoded",
                "username=admin&password=x", "Accept", "text/html");
        assertThat(csrfFail.statusCode()).isEqualTo(403);
        assertThat(csrfFail.body()).contains("无权访问", "安全校验未通过");

        HttpResponse<String> adminRedirect = get("/admin");
        assertThat(adminRedirect.statusCode()).isEqualTo(302);
        assertThat(header(adminRedirect, "Location")).endsWith("/admin/login");

        HttpResponse<String> apiAnonymous = get("/api/admin/forms", "Accept", "application/json");
        assertThat(apiAnonymous.statusCode()).isEqualTo(401);
        assertThat(header(apiAnonymous, "Content-Type")).contains("application/json");
        assertThat(apiAnonymous.body()).contains("未登录或会话已过期");

        HttpResponse<String> apiCsrf = post("/api/admin/forms", "application/json", "{}",
                "Accept", "application/json");
        assertThat(apiCsrf.statusCode()).isEqualTo(403);
        assertThat(apiCsrf.body()).contains("CSRF 校验失败");
    }

    @Test
    void realLoginAndCsrfProtectedAdminApiRoundTrip() throws Exception {
        HttpResponse<String> loginPage = get("/admin/login");
        assertThat(loginPage.statusCode()).isEqualTo(200);
        String masked = hiddenField(loginPage.body(), "_csrf");
        String xsrf = cookieValue("XSRF-TOKEN");
        assertThat(xsrf).isNotBlank();

        String form = "_csrf=" + URLEncoder.encode(masked, StandardCharsets.UTF_8)
                + "&username=" + ADMIN_USERNAME
                + "&password=" + URLEncoder.encode(ADMIN_PASSWORD, StandardCharsets.UTF_8);
        HttpResponse<String> login = post("/admin/login", "application/x-www-form-urlencoded", form);
        assertThat(login.statusCode()).isEqualTo(302);
        assertThat(header(login, "Location")).endsWith("/admin");
        assertThat(login.headers().allValues("Set-Cookie")).anyMatch(c -> c.startsWith("JSESSIONID="));

        HttpResponse<String> dashboard = get("/admin");
        assertThat(dashboard.statusCode()).isEqualTo(200);
        assertThat(dashboard.body()).contains("仪表盘", "表单总数");

        String apiToken = cookieValue("XSRF-TOKEN");
        assertThat(apiToken).isNotBlank();

        String createBody = """
                {"title":"HTTP Roundtrip","slug":"http-roundtrip","schema":{"fields":[
                  {"key":"name","type":"TEXT","label":"姓名","required":true}]}}
                """;
        HttpResponse<String> created = post("/api/admin/forms", "application/json", createBody,
                "X-XSRF-TOKEN", apiToken, "Accept", "application/json");
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.body()).contains("\"slug\":\"http-roundtrip\"").contains("\"status\":\"DRAFT\"");

        // Same request without the CSRF header is rejected.
        HttpResponse<String> noCsrf = post("/api/admin/forms", "application/json", createBody,
                "Accept", "application/json");
        assertThat(noCsrf.statusCode()).isEqualTo(403);
    }

    @Test
    void oversizedApiBodiesAreRejectedAtTheFilterLayer() throws Exception {
        String oversized = "{\"title\":\"" + "a".repeat(70_000) + "\"}";
        HttpResponse<String> response = post("/api/admin/forms", "application/json", oversized,
                "Accept", "application/json");

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(header(response, "Content-Type")).contains("application/json");
        assertThat(response.body()).contains("请求体过大");
    }
}
