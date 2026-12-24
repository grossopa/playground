package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Exercises locale switching and localized error pages through the real servlet container,
 * where error-page dispatch happens (MockMvc never renders the /error view).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class I18nHttpTest extends HttpTestSupport {

    @Test
    void queryParamSwitchesLanguageInTheSameResponseAndPersistsViaCookie() throws Exception {
        HttpResponse<String> zh = get("/", "Accept-Language", "en-US,en;q=0.9");
        assertThat(zh.statusCode()).isEqualTo(200);
        assertThat(zh.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("lang="));
        assertThat(zh.body()).contains("<html lang=\"zh-CN\">", "<h1>公开表单</h1>", "全部表单");

        HttpResponse<String> toEn = get("/?lang=en", "Accept-Language", "zh-CN,zh;q=0.9");
        assertThat(toEn.statusCode()).isEqualTo(200);
        assertThat(toEn.body()).contains("<html lang=\"en\">", "<h1>Public Forms</h1>", "All forms",
                "href=\"?lang=en\" aria-current=\"true\"", "Public Form Portal · Collect every response securely")
                .doesNotContain("公开表单", "全部表单");
        assertThat(toEn.headers().allValues("Set-Cookie")).anyMatch(c -> c.startsWith("lang=en;")
                && c.contains("Path=/") && c.contains("Max-Age=31536000") && c.contains("HttpOnly")
                && c.contains("SameSite=Lax"));

        HttpResponse<String> persisted = get("/", "Accept-Language", "zh-CN,zh;q=0.9");
        assertThat(persisted.body()).contains("<html lang=\"en\">", "<h1>Public Forms</h1>");

        HttpResponse<String> toJa = get("/?lang=ja");
        assertThat(toJa.statusCode()).isEqualTo(200);
        assertThat(toJa.body()).contains("<html lang=\"ja\">", "<h1>公開フォーム</h1>", "すべてのフォーム",
                "href=\"?lang=ja\" aria-current=\"true\"");
        assertThat(toJa.headers().allValues("Set-Cookie")).anyMatch(c -> c.startsWith("lang=ja;"));

        // Unsupported tags neither change the cookie nor the rendered language.
        HttpResponse<String> invalid = get("/?lang=fr");
        assertThat(invalid.statusCode()).isEqualTo(200);
        assertThat(invalid.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("lang="));
        assertThat(invalid.body()).contains("<html lang=\"ja\">", "<h1>公開フォーム</h1>")
                .doesNotContain("Public Forms");
        assertThat(get("/").body()).contains("<html lang=\"ja\">", "<h1>公開フォーム</h1>");
    }

    @Test
    void errorPagesFollowTheLanguageCookieAndQueryParam() throws Exception {
        HttpResponse<String> notFoundEn = get("/f/does-not-exist?lang=en", "Accept", "text/html");
        assertThat(notFoundEn.statusCode()).isEqualTo(404);
        assertThat(notFoundEn.headers().firstValue("Content-Type").orElse("")).startsWith("text/html");
        assertThat(notFoundEn.body()).contains("<html lang=\"en\">", "Page not found",
                "The content you requested does not exist or has been removed.", "Back to home",
                "href=\"?lang=en\"", "aria-label=\"Language\"")
                .doesNotContain("页面不存在", "返回首页");
        assertThat(notFoundEn.headers().allValues("Set-Cookie")).anyMatch(c -> c.startsWith("lang=en;"));

        cookies.getCookieStore().removeAll();
        HttpResponse<String> csrfEn = post("/admin/login", "application/x-www-form-urlencoded",
                "username=admin&password=x", "Accept", "text/html", "Cookie", "lang=en");
        assertThat(csrfEn.statusCode()).isEqualTo(403);
        assertThat(csrfEn.body()).contains("<html lang=\"en\">", "Access denied",
                "You do not have permission to access this page, or a security check failed.",
                "Back to home")
                .doesNotContain("无权访问");

        cookies.getCookieStore().removeAll();
        HttpResponse<String> notFoundJa = get("/f/does-not-exist", "Accept", "text/html", "Cookie", "lang=ja");
        assertThat(notFoundJa.statusCode()).isEqualTo(404);
        assertThat(notFoundJa.body()).contains("<html lang=\"ja\">", "ページが見つかりません",
                "お探しのコンテンツは存在しないか、削除されました。", "ホームへ戻る")
                .doesNotContain("页面不存在");

        cookies.getCookieStore().removeAll();
        HttpResponse<String> notFoundDefault = get("/f/does-not-exist", "Accept", "text/html");
        assertThat(notFoundDefault.statusCode()).isEqualTo(404);
        assertThat(notFoundDefault.body()).contains("<html lang=\"zh-CN\">", "页面不存在", "返回首页");
    }
}
