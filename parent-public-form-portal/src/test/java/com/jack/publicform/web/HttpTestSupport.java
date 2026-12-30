package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Value;

/**
 * Shared HTTP client plumbing for tests that exercise the real servlet container (random port).
 */
abstract class HttpTestSupport {

    static final String ADMIN_USERNAME = "admin";
    static final String ADMIN_PASSWORD = "Test-Admin-Pass-2026!";

    @Value("${local.server.port}")
    protected int port;

    protected CookieManager cookies;
    protected HttpClient client;

    @BeforeEach
    void setUpHttpClient() {
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        client = HttpClient.newBuilder()
                .cookieHandler(cookies)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    protected URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    protected HttpResponse<String> get(String path, String... headers) throws Exception {
        return send(HttpRequest.newBuilder(uri(path)).GET().timeout(Duration.ofSeconds(10)), headers);
    }

    protected HttpResponse<String> post(String path, String contentType, String body, String... headers)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        return send(builder, headers);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder, String... headers) throws Exception {
        for (int i = 0; i < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /**
     * Logs in through the real form-login flow and returns the raw XSRF token for API calls.
     */
    protected String loginAsAdminOverHttp() throws Exception {
        HttpResponse<String> page = get("/admin/login");
        assertThat(page.statusCode()).as("login page").isEqualTo(200);
        String csrf = hiddenField(page.body(), "_csrf");
        HttpResponse<String> login = post("/admin/login", "application/x-www-form-urlencoded",
                "username=" + URLEncoder.encode(ADMIN_USERNAME, StandardCharsets.UTF_8)
                        + "&password=" + URLEncoder.encode(ADMIN_PASSWORD, StandardCharsets.UTF_8)
                        + "&_csrf=" + URLEncoder.encode(csrf, StandardCharsets.UTF_8));
        assertThat(login.statusCode()).as("login redirect").isIn(302, 303);
        assertThat(header(login, "Location")).endsWith("/admin");
        HttpResponse<String> dashboard = get("/admin");
        assertThat(dashboard.statusCode()).as("dashboard").isEqualTo(200);
        String token = cookieValue("XSRF-TOKEN");
        assertThat(token).as("XSRF-TOKEN cookie after login").isNotNull();
        return token;
    }

    protected static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    protected String cookieValue(String name) {
        for (var cookie : cookies.getCookieStore().getCookies()) {
            if (cookie.getName().equals(name)) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * Extracts the value of an {@code <input>} element rendered with the given name.
     */
    static String hiddenField(String html, String name) {
        Matcher tag = Pattern.compile("<input[^>]*name=\"" + Pattern.quote(name) + "\"[^>]*>").matcher(html);
        assertThat(tag.find()).as("input field named " + name).isTrue();
        Matcher value = Pattern.compile("value=\"([^\"]*)\"").matcher(tag.group());
        assertThat(value.find()).as("value attribute on input " + name).isTrue();
        return value.group(1);
    }
}
