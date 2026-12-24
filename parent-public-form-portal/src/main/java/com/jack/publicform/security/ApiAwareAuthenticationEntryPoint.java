package com.jack.publicform.security;

import java.io.IOException;

import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.web.servlet.LocaleResolver;

import com.jack.publicform.i18n.Messages;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * API requests get a JSON 401; browser requests are redirected to the admin login page.
 */
public class ApiAwareAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final LoginUrlAuthenticationEntryPoint browserEntryPoint;
    private final Messages messages;
    private final LocaleResolver localeResolver;

    public ApiAwareAuthenticationEntryPoint(String loginPage, Messages messages, LocaleResolver localeResolver) {
        this.browserEntryPoint = new LoginUrlAuthenticationEntryPoint(loginPage);
        this.messages = messages;
        this.localeResolver = localeResolver;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException, ServletException {
        if (ClientInfo.path(request).startsWith("/api/")) {
            String message = messages.get(localeResolver.resolveLocale(request), "api.unauthorized");
            ApiErrorWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED, message);
            return;
        }
        browserEntryPoint.commence(request, response, authException);
    }
}
