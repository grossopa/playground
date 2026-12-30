package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jack.publicform.model.FieldType;
import com.jack.publicform.support.MutableClock;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.Cookie;

@SpringBootTest(properties = {
        "portal.security.token-min-fill=1500ms",
        "portal.security.submit-rate-limit=3",
        "portal.security.submit-rate-window=1m",
        "portal.security.login-rate-limit=4",
        "portal.security.login-rate-window=5m"
})
@AutoConfigureMockMvc
@Import(RateLimitAndAntiSpamFlowTest.ClockConfig.class)
class RateLimitAndAntiSpamFlowTest extends IntegrationTestSupport {

    static final Instant START = Instant.parse("2026-12-19T00:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    @Autowired
    private MutableClock clock;
    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void resetClock() {
        clock.set(START);
    }

    private MockHttpServletRequestBuilder timedPost(PublicPage page, String token, String name) {
        return post("/f/timed-form")
                .cookie(page.csrfCookie())
                .param("_csrf", page.csrf())
                .param("_ft", token)
                .param("f_name", name);
    }

    @Test
    void tokenIsTooFastThenAcceptedThenExpired() throws Exception {
        createPublished("timed-form", "计时测试", List.of(field("name", FieldType.TEXT, "姓名", true)));
        PublicPage page = openPublicForm("timed-form");

        MvcResult fast = mockMvc.perform(timedPost(page, page.formToken(), "张三"))
                .andExpect(status().is(422))
                .andReturn();
        String fastHtml = html(fast);
        assertThat(fastHtml).contains("提交过快，请稍等片刻后重新提交", "value=\"张三\"");
        assertThat(hiddenField(fastHtml, "_ft")).isEqualTo(page.formToken());
        assertThat(countRows("form_submission")).isZero();

        clock.advance(Duration.ofMillis(1499));
        MvcResult stillFast = mockMvc.perform(timedPost(page, page.formToken(), "张三"))
                .andExpect(status().is(422))
                .andReturn();
        assertThat(html(stillFast)).contains("提交过快，请稍等片刻后重新提交");
        assertThat(countRows("form_submission")).isZero();

        clock.advance(Duration.ofMillis(1));
        mockMvc.perform(timedPost(page, page.formToken(), "张三"))
                .andExpect(status().is3xxRedirection());
        assertThat(countRows("form_submission")).isEqualTo(1);

        // Replaying the same token after its 12h lifetime is rejected with a fresh token.
        clock.advance(Duration.ofHours(12));
        MvcResult expired = mockMvc.perform(timedPost(page, page.formToken(), "张三"))
                .andExpect(status().is(400))
                .andReturn();
        String expiredHtml = html(expired);
        assertThat(expiredHtml).contains("页面已过期，请重新填写并提交", "value=\"张三\"");
        assertThat(hiddenField(expiredHtml, "_ft")).isNotBlank().isNotEqualTo(page.formToken());
        assertThat(countRows("form_submission")).isEqualTo(1);

        // The freshly issued token can be used after the minimum fill time.
        clock.advance(Duration.ofMinutes(2));
        mockMvc.perform(timedPost(page, hiddenField(expiredHtml, "_ft"), "李四"))
                .andExpect(status().is3xxRedirection());
        assertThat(countRows("form_submission")).isEqualTo(2);
    }

    @Test
    void submitRateLimitIsPerIpAndSlugAndRecoversAfterWindow() throws Exception {
        createPublished("timed-form", "计时测试", List.of(field("name", FieldType.TEXT, "姓名", true)));
        createPublished("other-timed", "另一个表单", List.of(field("name", FieldType.TEXT, "姓名", true)));
        PublicPage pageA = openPublicForm("timed-form");
        clock.advance(Duration.ofSeconds(2));

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(timedPost(pageA, pageA.formToken(), "用户" + i))
                    .andExpect(status().is3xxRedirection());
        }
        assertThat(countRows("form_submission")).isEqualTo(3);

        MvcResult limited = mockMvc.perform(timedPost(pageA, pageA.formToken(), "第四次"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andReturn();
        assertThat(limited.getResponse().getHeader("Retry-After")).matches("\\d+");
        assertThat(Long.parseLong(limited.getResponse().getHeader("Retry-After"))).isBetween(1L, 60L);
        String limitedHtml = html(limited);
        assertThat(limitedHtml).contains("请求过于频繁", "/css/app.css");
        assertThat(limitedHtml).doesNotContain("<script").doesNotContain("style=");
        assertThat(limited.getResponse().getHeader("Content-Security-Policy"))
                .contains("default-src 'self'").contains("frame-ancestors 'none'");
        assertThat(limited.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(limited.getResponse().getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(limited.getResponse().getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(meterRegistry.get("portal.rate_limit.rejected").tag("rule", "submit").counter().count())
                .isPositive();
        assertThat(countRows("form_submission")).isEqualTo(3);

        // The same IP still has its own quota for a different slug.
        PublicPage pageB = openPublicForm("other-timed");
        clock.advance(Duration.ofSeconds(2));
        mockMvc.perform(post("/f/other-timed")
                        .cookie(pageB.csrfCookie())
                        .param("_csrf", pageB.csrf())
                        .param("_ft", pageB.formToken())
                        .param("f_name", "其他表单"))
                .andExpect(status().is3xxRedirection());
        assertThat(countRows("form_submission")).isEqualTo(4);

        // Once the sliding window has passed, the first form accepts submissions again.
        clock.advance(Duration.ofSeconds(61));
        mockMvc.perform(timedPost(pageA, pageA.formToken(), "窗口之后"))
                .andExpect(status().is3xxRedirection());
        assertThat(countRows("form_submission")).isEqualTo(5);
    }

    @Test
    void rateLimitPageFollowsLanguageCookie() throws Exception {
        CsrfPair anon = anonymousCsrf();
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(loginAttempt(anon, "bad-" + i))
                    .andExpect(status().is3xxRedirection());
        }
        MvcResult en = mockMvc.perform(loginAttempt(anon, "bad-en")
                        .cookie(new Cookie("lang", "en")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andReturn();
        String enHtml = html(en);
        assertThat(enHtml).contains("<html lang=\"en\">", "<title>Too many requests</title>",
                "Too many operations. Please try again in <strong>", "Back to home", "/css/app.css",
                "href=\"?lang=en\" class=\"active\"", "aria-label=\"Language\"");
        assertThat(enHtml).doesNotContain("请求过于频繁", "<script").doesNotContain("style=");
        assertThat(en.getResponse().getHeader("Content-Security-Policy")).contains("default-src 'self'");

        MvcResult ja = mockMvc.perform(loginAttempt(anon, "bad-ja")
                        .cookie(new Cookie("lang", "ja")))
                .andExpect(status().isTooManyRequests()).andReturn();
        String jaHtml = html(ja);
        assertThat(jaHtml).contains("<html lang=\"ja\">", "<title>リクエストが多すぎます</title>",
                "操作が頻繁すぎます。<strong>", "秒後にもう一度お試しください。",
                "href=\"?lang=ja\" class=\"active\"");
        assertThat(jaHtml).doesNotContain("请求过于频繁");
        assertThat(auditDetails("LOGIN_FAILED")).hasSize(4);
    }

    @Test
    void loginRateLimitAndAccountLockoutWorkTogether() throws Exception {
        CsrfPair anon = anonymousCsrf();
        for (int i = 0; i < 4; i++) {
            MvcResult failed = mockMvc.perform(loginAttempt(anon, "bad-" + i))
                    .andExpect(status().is3xxRedirection())
                    .andReturn();
            assertThat(failed.getResponse().getRedirectedUrl()).endsWith("/admin/login?error");
        }
        List<String> failedAudits = auditDetails("LOGIN_FAILED");
        assertThat(failedAudits).hasSize(4);

        MvcResult limited = mockMvc.perform(loginAttempt(anon, "bad-4"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andReturn();
        assertThat(html(limited)).contains("请求过于频繁");
        assertThat(meterRegistry.get("portal.rate_limit.rejected").tag("rule", "login").counter().count())
                .isPositive();
        assertThat(auditDetails("LOGIN_FAILED")).hasSize(4);
        assertThat(loginThrottle.isLocked(ADMIN_USERNAME)).isFalse();

        // After the login rate window passes, the fifth bad password locks the account.
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));
        mockMvc.perform(loginAttempt(anon, "bad-5"))
                .andExpect(status().is3xxRedirection());
        assertThat(loginThrottle.isLocked(ADMIN_USERNAME)).isTrue();

        // The correct password is rejected while locked.
        MvcResult lockedAttempt = mockMvc.perform(loginAttempt(anon, ADMIN_PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        assertThat(lockedAttempt.getResponse().getRedirectedUrl()).endsWith("/admin/login?error");
        assertThat(auditDetails("LOGIN_BLOCKED")).containsExactly("locked");

        // After the lockout duration the account unlocks.
        clock.advance(Duration.ofMinutes(10).plusSeconds(1));
        assertThat(loginThrottle.isLocked(ADMIN_USERNAME)).isFalse();
        AdminClient admin = loginAsAdmin();
        assertThat(admin.session()).isNotNull();
    }
}
