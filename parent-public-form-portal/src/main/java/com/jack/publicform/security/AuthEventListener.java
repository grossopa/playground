package com.jack.publicform.security;

import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationFailureLockedEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.jack.publicform.service.AuditService;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;

@Component
public class AuthEventListener {

    private final LoginThrottleService throttle;
    private final AuditService audit;
    private final IpHasher ipHasher;
    private final MeterRegistry metrics;

    public AuthEventListener(LoginThrottleService throttle, AuditService audit, IpHasher ipHasher,
                             MeterRegistry metrics) {
        this.throttle = throttle;
        this.audit = audit;
        this.ipHasher = ipHasher;
        this.metrics = metrics;
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        String username = event.getAuthentication().getName();
        throttle.reset(username);
        audit.record(username, "LOGIN_SUCCESS", "admin_user", null, null, currentIpHash());
        metrics.counter("portal.admin.login", "result", "success").increment();
    }

    @EventListener
    public void onFailure(AbstractAuthenticationFailureEvent event) {
        String username = truncate(event.getAuthentication().getName(), 64);
        if (event instanceof AuthenticationFailureLockedEvent) {
            audit.record(username, "LOGIN_BLOCKED", "admin_user", null, "locked", currentIpHash());
            metrics.counter("portal.admin.login", "result", "locked").increment();
            return;
        }
        if (event instanceof AuthenticationFailureBadCredentialsEvent) {
            throttle.recordFailure(username);
        }
        audit.record(username, "LOGIN_FAILED", "admin_user", null,
                event.getClass().getSimpleName(), currentIpHash());
        metrics.counter("portal.admin.login", "result", "failure").increment();
    }

    private String currentIpHash() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            HttpServletRequest request = servletAttributes.getRequest();
            return ipHasher.hash(ClientInfo.ip(request));
        }
        return null;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "unknown";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
