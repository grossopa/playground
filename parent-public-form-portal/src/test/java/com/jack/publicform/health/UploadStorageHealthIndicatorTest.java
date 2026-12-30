package com.jack.publicform.health;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import com.jack.publicform.config.PortalProperties;

class UploadStorageHealthIndicatorTest {

    private static PortalProperties withUploadDir(String dir) {
        return new PortalProperties(null, null, new PortalProperties.Upload(dir, true, null));
    }

    @Test
    void reportsUpWhenDirectoryCanBeCreated(@TempDir Path tempDir) {
        Path uploadDir = tempDir.resolve("nested/uploads");
        Health health = new UploadStorageHealthIndicator(withUploadDir(uploadDir.toString())).health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(Files.isDirectory(uploadDir)).isTrue();
    }

    @Test
    void reportsDownWhenUploadPathIsAFile(@TempDir Path tempDir) throws Exception {
        Path blocker = tempDir.resolve("not-a-dir");
        Files.writeString(blocker, "x");
        Health health = new UploadStorageHealthIndicator(withUploadDir(blocker.toString())).health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    }
}
