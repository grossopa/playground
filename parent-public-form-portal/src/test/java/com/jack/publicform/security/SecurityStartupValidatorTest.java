package com.jack.publicform.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import com.jack.publicform.config.PortalProperties;

class SecurityStartupValidatorTest {

    private static final String STRONG_SECRET = "prod-secret-0123456789abcdef0123456789abcdef";
    private static final String STRONG_PASSWORD = "Vault-Key-2026#North";

    private static PortalProperties properties(String password, String secret, boolean strict) {
        return new PortalProperties(
                new PortalProperties.Admin("admin", "管理员", password),
                new PortalProperties.Security(secret, strict, strict, strict,
                        Duration.ofMillis(1500), Duration.ofHours(12),
                        5, Duration.ofMinutes(1), 15, Duration.ofMinutes(5),
                        5, Duration.ofMinutes(10), DataSize.ofKilobytes(256), "memory"),
                new PortalProperties.Upload("./data/uploads", true, Duration.ofHours(24)));
    }

    @Test
    void strictModeAcceptsStrongProductionSettings() {
        assertThatCode(() -> new SecurityStartupValidator(properties(STRONG_PASSWORD, STRONG_SECRET, true),
                "jdbc:postgresql://db:5432/portal").afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void strictModeRejectsWeakSettingsAndListsEveryProblem() {
        assertThatThrownBy(() -> new SecurityStartupValidator(
                properties("admin12345678!", STRONG_SECRET, true), "jdbc:h2:mem:x").afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PORTAL_ADMIN_PASSWORD")
                .hasMessageContaining("PostgreSQL");
        assertThatThrownBy(() -> new SecurityStartupValidator(
                properties(SecurityStartupValidator.DEV_ADMIN_PASSWORD, "dev-only-short", true),
                "jdbc:postgresql://db/portal").afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PORTAL_APP_SECRET")
                .hasMessageContaining("PORTAL_ADMIN_PASSWORD");
        assertThatThrownBy(() -> new SecurityStartupValidator(
                new PortalProperties(
                        new PortalProperties.Admin("admin", "管理员", STRONG_PASSWORD),
                        new PortalProperties.Security(STRONG_SECRET, false, false, true,
                                Duration.ofMillis(1500), Duration.ofHours(12),
                                5, Duration.ofMinutes(1), 15, Duration.ofMinutes(5),
                                5, Duration.ofMinutes(10), DataSize.ofKilobytes(256), "memory"),
                        null),
                "jdbc:postgresql://db/portal").afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cookie-secure")
                .hasMessageContaining("hsts-enabled");
    }

    @Test
    void nonStrictModeOnlyWarnsForDevelopmentDefaults() {
        assertThatCode(() -> new SecurityStartupValidator(
                properties(SecurityStartupValidator.DEV_ADMIN_PASSWORD, "dev-only-secret", false),
                "jdbc:h2:mem:dev").afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingSections() {
        assertThatThrownBy(() -> new SecurityStartupValidator(new PortalProperties(null, null, null), "")
                .afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("portal.security");
        PortalProperties noAdmin = new PortalProperties(null,
                properties(STRONG_PASSWORD, STRONG_SECRET, true).security(), null);
        assertThatThrownBy(() -> new SecurityStartupValidator(noAdmin, "jdbc:postgresql://x")
                .afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("portal.admin");
    }
}
