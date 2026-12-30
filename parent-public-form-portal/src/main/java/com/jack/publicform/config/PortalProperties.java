package com.jack.publicform.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties(prefix = "portal")
public record PortalProperties(Admin admin, Security security, Upload upload) {

    public PortalProperties {
        if (upload == null) {
            upload = new Upload("./data/uploads", true, Duration.ofHours(24));
        }
    }

    public record Admin(String username, String displayName, String password) {
    }

    public record Upload(String dir, boolean cleanupEnabled, Duration orphanRetention) {

        public Upload {
            if (dir == null || dir.isBlank()) {
                dir = "./data/uploads";
            }
            if (orphanRetention == null || orphanRetention.isNegative()) {
                orphanRetention = Duration.ofHours(24);
            }
        }
    }

    public record Security(
            String appSecret,
            boolean cookieSecure,
            boolean hstsEnabled,
            boolean strict,
            Duration tokenMinFill,
            Duration tokenMaxAge,
            int submitRateLimit,
            Duration submitRateWindow,
            int loginRateLimit,
            Duration loginRateWindow,
            int lockoutThreshold,
            Duration lockoutDuration,
            DataSize maxApiBodySize,
            String rateLimitStore) {
    }
}
