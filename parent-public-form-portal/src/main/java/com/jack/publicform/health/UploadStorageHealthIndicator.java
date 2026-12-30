package com.jack.publicform.health;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import com.jack.publicform.config.PortalProperties;

/**
 * Reports whether the upload directory can be created and written to, so a read-only or
 * full volume shows up as DOWN in /actuator/health before users hit upload failures.
 */
@Component
public class UploadStorageHealthIndicator implements HealthIndicator {

    private final Path dir;

    public UploadStorageHealthIndicator(PortalProperties properties) {
        this.dir = Path.of(properties.upload().dir()).toAbsolutePath().normalize();
    }

    @Override
    public Health health() {
        try {
            Files.createDirectories(dir);
            if (Files.isDirectory(dir) && Files.isWritable(dir)) {
                return Health.up().withDetail("path", dir.toString()).build();
            }
            return Health.down().withDetail("path", dir.toString()).withDetail("writable", false).build();
        } catch (IOException | SecurityException e) {
            return Health.down(e).withDetail("path", dir.toString()).build();
        }
    }
}
