package com.jack.publicform.security;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.jack.publicform.config.PortalProperties;
import com.jack.publicform.model.AdminUser;
import com.jack.publicform.repo.AdminUserRepository;

@Component
public class AdminAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountInitializer.class);

    private final AdminUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final PortalProperties properties;
    private final Clock clock;

    public AdminAccountInitializer(AdminUserRepository users, PasswordEncoder passwordEncoder,
                                   PortalProperties properties, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        String username = properties.admin().username();
        if (username == null || username.isBlank() || username.length() > 64) {
            throw new IllegalStateException("portal.admin.username 无效");
        }
        if (users.findByUsername(username).isPresent()) {
            return;
        }
        String password = properties.admin().password();
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("portal.admin.password 不能为空");
        }
        String displayName = properties.admin().displayName();
        if (displayName == null || displayName.isBlank()) {
            displayName = "管理员";
        }
        users.insert(new AdminUser(
                UUID.randomUUID().toString(),
                username,
                passwordEncoder.encode(password),
                displayName.length() > 100 ? displayName.substring(0, 100) : displayName,
                true,
                OffsetDateTime.now(clock)));
        log.info("Initialized admin account '{}'", username);
    }
}
