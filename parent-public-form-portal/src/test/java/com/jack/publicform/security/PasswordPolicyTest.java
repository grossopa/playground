package com.jack.publicform.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

    @Test
    void acceptsStrongPasswordNotTiedToUsername() {
        assertThat(PasswordPolicy.violations("admin", "Vault-Key-2026#North")).isEmpty();
    }

    @Test
    void reportsLengthClassDefaultAndUsernameViolations() {
        assertThat(PasswordPolicy.violations("admin", null)).containsExactly("密码不能为空");
        assertThat(PasswordPolicy.violations("admin", "   ")).containsExactly("密码不能为空");
        assertThat(PasswordPolicy.violations("admin", "Short1!")).anyMatch(p -> p.contains("长度"));
        assertThat(PasswordPolicy.violations("admin", "onlylowercaseletters")).anyMatch(p -> p.contains("三类"));
        assertThat(PasswordPolicy.violations("admin", "Admin#Dev2026")).anyMatch(p -> p.contains("默认值"));
        assertThat(PasswordPolicy.violations("admin", "My-Admin-2026#Pass")).anyMatch(p -> p.contains("用户名"));
        assertThat(PasswordPolicy.violations("admin", "Aa1!" + "x".repeat(130)))
                .anyMatch(p -> p.contains("长度"));
    }

    @Test
    void usernameCheckIsCaseInsensitiveAndOptional() {
        assertThat(PasswordPolicy.violations("Root", "Super-ROOT-2026#x")).anyMatch(p -> p.contains("用户名"));
        assertThat(PasswordPolicy.violations(null, "Vault-Key-2026#North")).isEmpty();
        assertThat(PasswordPolicy.violations(" ", "Vault-Key-2026#North")).isEmpty();
    }
}
