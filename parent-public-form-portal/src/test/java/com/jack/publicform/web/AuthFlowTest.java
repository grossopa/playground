package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class AuthFlowTest extends IntegrationTestSupport {

    @Test
    void adminPagesRedirectAnonymousUsersToLogin() throws Exception {
        MvcResult page = mockMvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        assertThat(page.getResponse().getRedirectedUrl()).endsWith("/admin/login");
        mockMvc.perform(get("/admin/forms")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/admin/audit")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/api/admin/forms")).andExpect(status().isUnauthorized());
    }

    @Test
    void apiReturnsJsonErrorsForUnauthenticatedAndCsrfFailures() throws Exception {
        mockMvc.perform(get("/api/admin/forms"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("未登录或会话已过期"));

        // A valid CSRF token alone does not authenticate the caller.
        CsrfPair anon = anonymousCsrf();
        mockMvc.perform(jsonPost("/api/admin/forms", "{}")
                        .cookie(anon.cookie())
                        .header("X-XSRF-TOKEN", anon.raw()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("未登录或会话已过期"));

        AdminClient admin = loginAsAdmin();
        // Authenticated but no CSRF header -> 403 JSON.
        mockMvc.perform(post("/api/admin/forms")
                        .session(admin.session())
                        .cookie(admin.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("CSRF 校验失败"));
        // Wrong CSRF header -> 403 JSON.
        mockMvc.perform(jsonPost("/api/admin/forms", "{}")
                        .session(admin.session())
                        .cookie(admin.csrfCookie())
                        .header("X-XSRF-TOKEN", "wrong-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("CSRF 校验失败"));
    }

    @Test
    void formPostWithoutCsrfIsRejectedBeforeAuthentication() throws Exception {
        AdminClient admin = loginAsAdmin();
        mockMvc.perform(post("/api/admin/forms/" + "x" + "/publish").session(admin.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("CSRF 校验失败"));

        MvcResult html = mockMvc.perform(post("/admin/login")
                        .accept(MediaType.TEXT_HTML)
                        .param("username", ADMIN_USERNAME)
                        .param("password", ADMIN_PASSWORD))
                .andExpect(status().isForbidden())
                .andReturn();
        // Rendered through the shared /error page when the client accepts HTML; the request must not reach authentication.
        String body = html.getResponse().getContentAsString();
        assertThat(body).doesNotContain("BCrypt").doesNotContain("Exception");
        assertThat(auditActions()).containsOnly("LOGIN_SUCCESS");
        assertThat(loginThrottle.isLocked(ADMIN_USERNAME)).isFalse();
    }

    @Test
    void realLoginCreatesSessionAndLogoutEndsIt() throws Exception {
        AdminClient admin = loginAsAdmin();

        MvcResult dashboard = mockMvc.perform(get("/admin")
                        .session(admin.session())
                        .cookie(admin.csrfCookie()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(html(dashboard)).contains("仪表盘", "表单总数");

        MvcResult logout = mockMvc.perform(asAdmin(admin, post("/admin/logout")))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        assertThat(logout.getResponse().getRedirectedUrl()).endsWith("/admin/login?logout");

        MvcResult loginPage = mockMvc.perform(get("/admin/login").param("logout", ""))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(html(loginPage)).contains("您已安全退出登录");

        mockMvc.perform(get("/admin")).andExpect(status().is3xxRedirection());
        assertThat(auditActions()).contains("LOGIN_SUCCESS", "LOGOUT");
        assertThat(auditDetails("LOGOUT")).hasSize(1);
    }

    @Test
    void wrongPasswordRedirectsBackToLoginAndIsAudited() throws Exception {
        CsrfPair anon = anonymousCsrf();

        MvcResult failed = mockMvc.perform(loginAttempt(anon, "wrong-password"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        assertThat(failed.getResponse().getRedirectedUrl()).endsWith("/admin/login?error");
        assertThat(auditActions()).contains("LOGIN_FAILED");
        assertThat(auditDetails("LOGIN_FAILED")).containsExactly("AuthenticationFailureBadCredentialsEvent");
    }

    @Test
    void accountIsTemporarilyLockedAfterRepeatedFailures() throws Exception {
        CsrfPair anon = anonymousCsrf();
        for (int i = 0; i < 5; i++) {
            MvcResult failed = mockMvc.perform(loginAttempt(anon, "bad-password-" + i))
                    .andExpect(status().is3xxRedirection())
                    .andReturn();
            assertThat(failed.getResponse().getRedirectedUrl()).endsWith("/admin/login?error");
        }
        assertThat(loginThrottle.isLocked(ADMIN_USERNAME)).isTrue();

        // Even the correct password is rejected while the lock is active.
        MvcResult locked = mockMvc.perform(loginAttempt(anon, ADMIN_PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        assertThat(locked.getResponse().getRedirectedUrl()).endsWith("/admin/login?error");
        assertThat(auditActions()).contains("LOGIN_FAILED", "LOGIN_BLOCKED");
        assertThat(auditDetails("LOGIN_BLOCKED")).containsExactly("locked");
    }

    @Test
    void successfulLoginResetsTheFailureCounter() throws Exception {
        CsrfPair anon = anonymousCsrf();
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(loginAttempt(anon, "bad-" + i))
                    .andExpect(status().is3xxRedirection());
        }
        AdminClient admin = loginAsAdmin();
        assertThat(admin.session()).isNotNull();
        // After a successful login the counter is cleared: 4 more failures must not lock the account yet.
        for (int i = 0; i < 4; i++) {
            MvcResult failed = mockMvc.perform(loginAttempt(anon, "bad-again-" + i))
                    .andExpect(status().is3xxRedirection())
                    .andReturn();
            assertThat(failed.getResponse().getRedirectedUrl()).endsWith("/admin/login?error");
        }
        assertThat(loginThrottle.isLocked(ADMIN_USERNAME)).isFalse();
    }
}
