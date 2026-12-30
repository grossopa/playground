package com.jack.publicform.security;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.jack.publicform.config.PortalProperties;

/**
 * Fails fast when strict (production) security settings are incomplete or still use
 * the built-in development credentials.
 */
@Component
public class SecurityStartupValidator implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(SecurityStartupValidator.class);

    public static final String DEV_SECRET_PREFIX = "dev-only-";
    public static final String DEV_ADMIN_PASSWORD = "Admin#Dev2026";

    private final PortalProperties properties;
    private final String datasourceUrl;

    public SecurityStartupValidator(PortalProperties properties,
                                    @Value("${spring.datasource.url:}") String datasourceUrl) {
        this.properties = properties;
        this.datasourceUrl = datasourceUrl;
    }

    @Override
    public void afterPropertiesSet() {
        PortalProperties.Security security = properties.security();
        PortalProperties.Admin admin = properties.admin();
        List<String> problems = new ArrayList<>();
        if (security == null) {
            throw new IllegalStateException("portal.security 配置缺失");
        }
        if (admin == null) {
            throw new IllegalStateException("portal.admin 配置缺失");
        }
        String secret = security.appSecret();
        String password = admin.password();
        if (security.strict()) {
            if (secret == null || secret.length() < 32 || secret.startsWith(DEV_SECRET_PREFIX)) {
                problems.add("PORTAL_APP_SECRET 必须是至少 32 个字符的随机密钥");
            }
            if (password == null || password.length() < 12 || DEV_ADMIN_PASSWORD.equals(password)) {
                problems.add("PORTAL_ADMIN_PASSWORD 必须是至少 12 个字符且非默认值的强密码");
            } else {
                for (String violation : PasswordPolicy.violations(admin.username(), password)) {
                    problems.add("PORTAL_ADMIN_PASSWORD " + violation);
                }
            }
            if (!security.cookieSecure()) {
                problems.add("生产模式要求 portal.security.cookie-secure=true");
            }
            if (!security.hstsEnabled()) {
                problems.add("生产模式要求 portal.security.hsts-enabled=true");
            }
            if (!datasourceUrl.startsWith("jdbc:postgresql:")) {
                problems.add("生产模式要求使用 PostgreSQL（PORTAL_DB_URL 需以 jdbc:postgresql: 开头）");
            }
            if (!problems.isEmpty()) {
                throw new IllegalStateException("生产安全配置不完整: " + String.join("; ", problems));
            }
            log.info("Strict security mode active");
        } else {
            if (secret == null || secret.startsWith(DEV_SECRET_PREFIX)) {
                log.warn("开发模式正在使用内置密钥，请勿用于生产环境");
            }
            if (password == null || password.length() < 8 || DEV_ADMIN_PASSWORD.equals(password)) {
                log.warn("开发模式正在使用默认管理员密码，请勿用于生产环境");
            }
        }
    }
}
