package com.jack.publicform.i18n;

import java.time.Duration;
import java.util.Locale;

import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.servlet.LocaleResolver;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class PortalLocaleResolver implements LocaleResolver {

    public static final String COOKIE_NAME = "lang";
    public static final Locale DEFAULT_LOCALE = Locale.SIMPLIFIED_CHINESE;

    private static final Duration COOKIE_MAX_AGE = Duration.ofDays(365);

    private final boolean cookieSecure;

    public PortalLocaleResolver(boolean cookieSecure) {
        this.cookieSecure = cookieSecure;
    }

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        String requested = request.getParameter(COOKIE_NAME);
        if (requested != null) {
            Locale locale = fromTag(requested);
            if (locale != null) {
                return locale;
            }
        }
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE_NAME.equals(cookie.getName())) {
                    Locale locale = fromTag(cookie.getValue());
                    if (locale != null) {
                        return locale;
                    }
                }
            }
        }
        return DEFAULT_LOCALE;
    }

    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        Locale supported = locale == null ? null : fromTag(locale.getLanguage());
        if (supported == null) {
            return;
        }
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, tag(supported))
                .path("/")
                .maxAge(COOKIE_MAX_AGE)
                .httpOnly(true)
                .sameSite("Lax")
                .secure(cookieSecure)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        LocaleContextHolder.setLocale(supported);
    }

    private static String tag(Locale locale) {
        if (Locale.ENGLISH.equals(locale)) {
            return "en";
        }
        if (Locale.JAPANESE.equals(locale)) {
            return "ja";
        }
        return "zh";
    }

    private static Locale fromTag(String tag) {
        return switch (tag) {
            case "zh" -> Locale.SIMPLIFIED_CHINESE;
            case "en" -> Locale.ENGLISH;
            case "ja" -> Locale.JAPANESE;
            default -> null;
        };
    }
}
