package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.jack.publicform.form.FormRequest;
import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FormDefinition;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.security.LoginThrottleService;
import com.jack.publicform.security.RateLimitService;
import com.jack.publicform.service.FormService;
import com.jack.publicform.service.SubmissionService;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

abstract class IntegrationTestSupport {

    protected static final String ADMIN_USERNAME = HttpTestSupport.ADMIN_USERNAME;
    protected static final String ADMIN_PASSWORD = HttpTestSupport.ADMIN_PASSWORD;
    protected static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected FormService formService;
    @Autowired
    protected SubmissionService submissionService;
    @Autowired
    protected JdbcClient jdbc;
    @Autowired
    protected RateLimitService rateLimits;
    @Autowired
    protected LoginThrottleService loginThrottle;

    protected record AdminClient(MockHttpSession session, Cookie csrfCookie, String csrfRaw) {
    }

    protected record CsrfPair(Cookie cookie, String masked, String raw) {
    }

    protected record PublicPage(Cookie csrfCookie, String csrf, String formToken, String html) {
    }

    @BeforeEach
    void resetSharedState() {
        jdbc.sql("DELETE FROM form_submission").update();
        jdbc.sql("DELETE FROM form_def").update();
        jdbc.sql("DELETE FROM audit_log").update();
        rateLimits.reset();
        loginThrottle.clear();
    }

    protected static String html(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    protected static Cookie cookie(MvcResult result, String name) {
        Cookie cookie = result.getResponse().getCookie(name);
        assertThat(cookie).as("response cookie " + name).isNotNull();
        return cookie;
    }

    /**
     * Extracts the value of an {@code <input>} element rendered with the given name.
     */
    protected static String hiddenField(String html, String name) {
        return HttpTestSupport.hiddenField(html, name);
    }

    protected static String referencedValue(String url) {
        Matcher matcher = Pattern.compile("ref=([0-9A-Z]{10})").matcher(url);
        assertThat(matcher.find()).as("reference in redirect url " + url).isTrue();
        return matcher.group(1);
    }

    protected CsrfPair anonymousCsrf() throws Exception {
        MvcResult page = mockMvc.perform(get("/admin/login")).andExpect(status().isOk()).andReturn();
        Cookie cookie = cookie(page, "XSRF-TOKEN");
        return new CsrfPair(cookie, hiddenField(html(page), "_csrf"), cookie.getValue());
    }

    protected AdminClient loginAsAdmin() throws Exception {
        MvcResult page = mockMvc.perform(get("/admin/login")).andExpect(status().isOk()).andReturn();
        Cookie cookie = cookie(page, "XSRF-TOKEN");
        String masked = hiddenField(html(page), "_csrf");

        MvcResult login = mockMvc.perform(post("/admin/login")
                        .cookie(cookie)
                        .param("username", ADMIN_USERNAME)
                        .param("password", ADMIN_PASSWORD)
                        .param("_csrf", masked))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        assertThat(login.getResponse().getRedirectedUrl()).endsWith("/admin");
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(session).as("authenticated session").isNotNull();

        MvcResult dashboard = mockMvc.perform(get("/admin").session(session))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession authenticated = (MockHttpSession) dashboard.getRequest().getSession(false);
        Cookie csrfCookie = cookie(dashboard, "XSRF-TOKEN");
        return new AdminClient(authenticated, csrfCookie, csrfCookie.getValue());
    }

    protected MockHttpServletRequestBuilder asAdmin(AdminClient admin, MockHttpServletRequestBuilder builder) {
        return builder.session(admin.session())
                .cookie(admin.csrfCookie())
                .header("X-XSRF-TOKEN", admin.csrfRaw());
    }

    protected MockMultipartHttpServletRequestBuilder asAdmin(AdminClient admin,
                                                             MockMultipartHttpServletRequestBuilder builder) {
        return builder.session(admin.session())
                .cookie(admin.csrfCookie())
                .header("X-XSRF-TOKEN", admin.csrfRaw());
    }

    protected MockHttpServletRequestBuilder loginAttempt(CsrfPair csrf, String password) {
        return post("/admin/login")
                .cookie(csrf.cookie())
                .param("username", ADMIN_USERNAME)
                .param("password", password)
                .param("_csrf", csrf.masked());
    }

    protected static FieldDef field(String key, FieldType type, String label, boolean required, String... options) {
        return new FieldDef(key, type, label, required, null, null, List.of(options), FieldConstraints.NONE);
    }

    protected FormDefinition createDraft(String slug, String title, List<FieldDef> fields) {
        return formService.create(new FormRequest(title, slug, "", FormSettings.DEFAULT, new FormSchema(fields)),
                "test-admin", "iphash");
    }

    protected FormDefinition createPublished(String slug, String title, List<FieldDef> fields) {
        FormDefinition draft = createDraft(slug, title, fields);
        return formService.publish(draft.id(), "test-admin", "iphash");
    }

    protected PublicPage openPublicForm(String slug) throws Exception {
        MvcResult page = mockMvc.perform(get("/f/" + slug)).andExpect(status().isOk()).andReturn();
        String body = html(page);
        return new PublicPage(cookie(page, "XSRF-TOKEN"), hiddenField(body, "_csrf"),
                hiddenField(body, "_ft"), body);
    }

    protected MockHttpServletRequestBuilder publicPost(String slug, PublicPage page) {
        return post("/f/" + slug)
                .cookie(page.csrfCookie())
                .param("_csrf", page.csrf())
                .param("_ft", page.formToken());
    }

    protected long countRows(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Long.class).single();
    }

    protected List<String> auditActions() {
        return jdbc.sql("SELECT action FROM audit_log ORDER BY created_at, action").query(String.class).list();
    }

    protected List<String> auditDetails(String action) {
        return jdbc.sql("SELECT detail FROM audit_log WHERE action = :action ORDER BY created_at")
                .param("action", action).query(String.class).list();
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> parseMap(MvcResult result) throws Exception {
        return JSON.readValue(html(result), Map.class);
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> parseMap(String json) {
        return JSON.readValue(json, Map.class);
    }

    protected MockHttpServletRequestBuilder jsonPost(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
