package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.jack.publicform.config.PortalProperties;
import com.jack.publicform.model.AdminUser;
import com.jack.publicform.repo.AdminUserRepository;
import com.jack.publicform.security.AdminAccountInitializer;

@SpringBootTest
class AdminPasswordRotationTest {

    private static final String ROTATED_PASSWORD = "Rotated-Secret-2026#X";

    @Autowired
    private PortalProperties properties;
    @Autowired
    private AdminUserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AdminAccountInitializer initializer;

    private PortalProperties withAdmin(String displayName, String password) {
        return new PortalProperties(
                new PortalProperties.Admin(properties.admin().username(), displayName, password),
                properties.security(), properties.upload());
    }

    private void runWith(PortalProperties props) {
        new AdminAccountInitializer(users, passwordEncoder, props, Clock.systemUTC())
                .run(new DefaultApplicationArguments());
    }

    @Test
    void changedPropertiesRotatePasswordAndDisplayNameWithoutDuplicatingAccount() {
        String username = properties.admin().username();
        String originalPassword = properties.admin().password();
        AdminUser before = users.findByUsername(username).orElseThrow();
        try {
            runWith(withAdmin("轮换后的管理员", ROTATED_PASSWORD));
            AdminUser rotated = users.findByUsername(username).orElseThrow();
            assertThat(passwordEncoder.matches(ROTATED_PASSWORD, rotated.passwordHash())).isTrue();
            assertThat(passwordEncoder.matches(originalPassword, rotated.passwordHash())).isFalse();
            assertThat(rotated.displayName()).isEqualTo("轮换后的管理员");
            assertThat(users.count()).isEqualTo(1L);

            // Running again with the same properties is a no-op (hash is not re-encoded).
            runWith(withAdmin("轮换后的管理员", ROTATED_PASSWORD));
            assertThat(users.findByUsername(username).orElseThrow().passwordHash())
                    .isEqualTo(rotated.passwordHash());
        } finally {
            initializer.run(new DefaultApplicationArguments());
        }
        AdminUser restored = users.findByUsername(username).orElseThrow();
        assertThat(passwordEncoder.matches(originalPassword, restored.passwordHash())).isTrue();
        assertThat(restored.displayName()).isEqualTo(before.displayName());
        assertThat(users.count()).isEqualTo(1L);
    }
}
