package com.jack.publicform.security;

import java.io.IOException;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.LocaleResolver;

import com.jack.publicform.config.PortalProperties;
import com.jack.publicform.form.FormPatterns;
import com.jack.publicform.i18n.Messages;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Per-IP rate limiting for the two unauthenticated POST entry points (public submission and admin login).
 * Placed inside the Spring Security chain right after CSRF verification so that requests without a valid
 * CSRF token cannot exhaust a victim's quota, and so security response headers are already present.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final RateLimitService limiter;
    private final PortalProperties properties;
    private final IpHasher ipHasher;
    private final Messages messages;
    private final LocaleResolver localeResolver;

    public RateLimitFilter(RateLimitService limiter, PortalProperties properties, IpHasher ipHasher,
                           Messages messages, LocaleResolver localeResolver) {
        this.limiter = limiter;
        this.properties = properties;
        this.ipHasher = ipHasher;
        this.messages = messages;
        this.localeResolver = localeResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimitService.Decision decision = null;
        String rule = null;
        if ("POST".equalsIgnoreCase(request.getMethod())) {
            String path = ClientInfo.path(request);
            PortalProperties.Security security = properties.security();
            if ("/admin/login".equals(path)) {
                rule = "login";
                decision = limiter.tryAcquire("login:" + ClientInfo.ip(request),
                        security.loginRateLimit(), security.loginRateWindow());
            } else if (FormPatterns.SUBMIT_PATH.matcher(path).matches()) {
                rule = "submit";
                decision = limiter.tryAcquire("submit:" + ClientInfo.ip(request) + ":" + path.substring(3),
                        security.submitRateLimit(), security.submitRateWindow());
            }
        }
        if (decision != null && !decision.allowed()) {
            log.warn("Rate limit exceeded rule={} path={} ipHash={}", rule, ClientInfo.path(request),
                    ipHasher.hash(ClientInfo.ip(request)));
            writeTooManyRequests(response, decision.retryAfterSeconds(), localeResolver.resolveLocale(request));
            return;
        }
        chain.doFilter(request, response);
    }

    private void writeTooManyRequests(HttpServletResponse response, long retryAfterSeconds, Locale locale)
            throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
        response.setContentType("text/html;charset=UTF-8");
        String lang = locale.getLanguage();
        String title = messages.get(locale, "ratelimit.title");
        String message = messages.get(locale, "ratelimit.message", Long.toString(retryAfterSeconds));
        String home = messages.get(locale, "ratelimit.home");
        String langLabel = html(messages.get(locale, "nav.language"));
        String links = String.join("\n",
                langLink(lang, "zh", "zh-CN", "中文"),
                langLink(lang, "en", "en", "English"),
                langLink(lang, "ja", "ja", "日本語"));
        response.getWriter().write("""
                <!DOCTYPE html>
                <html lang="%s">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>%s</title>
                  <link rel="stylesheet" href="/css/app.css">
                </head>
                <body class="simple-page">
                  <main class="simple-card">
                    <p class="simple-code">429</p>
                    <h1>%s</h1>
                    <p>%s</p>
                    <p><a href="/">%s</a></p>
                    <div class="lang-switch-wrap">
                      <div class="lang-switch" role="group" aria-label="%s">
                %s
                      </div>
                    </div>
                  </main>
                </body>
                </html>
                """.formatted(locale.toLanguageTag(), html(title), html(title), message, html(home), langLabel, links));
    }

    private static String langLink(String current, String tag, String hreflang, String label) {
        String cls = current.equals(tag) ? " class=\"active\"" : "";
        return "                        <a href=\"?lang=" + tag + "\"" + cls + " hreflang=\"" + hreflang + "\">"
                + label + "</a>";
    }

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
