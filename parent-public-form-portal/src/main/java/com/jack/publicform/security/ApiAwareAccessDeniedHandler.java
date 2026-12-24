package com.jack.publicform.security;

import java.io.IOException;
import java.util.Locale;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.servlet.LocaleResolver;

import com.jack.publicform.i18n.Messages;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * API requests get a JSON 403 (including CSRF failures); browser requests render the 403 error page.
 */
public class ApiAwareAccessDeniedHandler implements AccessDeniedHandler {

    private final Messages messages;
    private final LocaleResolver localeResolver;

    public ApiAwareAccessDeniedHandler(Messages messages, LocaleResolver localeResolver) {
        this.messages = messages;
        this.localeResolver = localeResolver;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException, ServletException {
        if (ClientInfo.path(request).startsWith("/api/")) {
            Locale locale = localeResolver.resolveLocale(request);
            String message = messages.get(locale,
                    accessDeniedException instanceof CsrfException ? "api.csrfFailed" : "api.forbidden");
            ApiErrorWriter.write(response, HttpServletResponse.SC_FORBIDDEN, message);
            return;
        }
        response.sendError(HttpServletResponse.SC_FORBIDDEN);
    }
}
