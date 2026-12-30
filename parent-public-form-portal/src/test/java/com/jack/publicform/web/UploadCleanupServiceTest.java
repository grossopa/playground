package com.jack.publicform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.jack.publicform.config.PortalProperties;
import com.jack.publicform.form.FormRequest;
import com.jack.publicform.model.FieldConstraints;
import com.jack.publicform.model.FieldDef;
import com.jack.publicform.model.FieldType;
import com.jack.publicform.model.FieldWidth;
import com.jack.publicform.model.FormSchema;
import com.jack.publicform.model.FormSettings;
import com.jack.publicform.model.LayoutBlock;
import com.jack.publicform.service.FormService;
import com.jack.publicform.service.UploadCleanupService;

@SpringBootTest
class UploadCleanupServiceTest {

    private static final Path UPLOAD_DIR = createTempDir();

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("portal-upload-cleanup");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("portal.upload.dir", UPLOAD_DIR::toString);
    }

    @Autowired
    private UploadCleanupService cleanup;
    @Autowired
    private FormService formService;
    @Autowired
    private PortalProperties properties;
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void cleanDatabaseAndDirectory() throws IOException {
        jdbc.sql("DELETE FROM form_submission").update();
        jdbc.sql("DELETE FROM form_def").update();
        jdbc.sql("DELETE FROM audit_log").update();
        try (var entries = Files.list(UPLOAD_DIR)) {
            for (Path path : entries.toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private Path file(String name, Duration age) throws IOException {
        Path path = UPLOAD_DIR.resolve(name);
        Files.writeString(path, "image-bytes");
        Files.setLastModifiedTime(path, FileTime.from(Instant.now().minus(age)));
        return path;
    }

    private void createFormReferencing(String fileName) {
        FormSchema schema = new FormSchema(
                List.of(new FieldDef("name", FieldType.TEXT, "姓名", true, null, null, List.of(),
                        FieldConstraints.NONE)),
                List.of(LayoutBlock.field("name", FieldWidth.FULL),
                        LayoutBlock.image(FieldWidth.FULL, "/uploads/" + fileName, "标题图", "说明")));
        formService.create(new FormRequest("清理测试", "cleanup-test", "", FormSettings.DEFAULT, schema),
                "test-admin", "iphash");
    }

    @Test
    void deletesOnlyOldUnreferencedUploads() throws IOException {
        String referencedName = UUID.randomUUID() + ".png";
        createFormReferencing(referencedName);
        Path referencedOld = file(referencedName, Duration.ofDays(3));

        Path orphanOld = file(UUID.randomUUID() + ".jpg", Duration.ofDays(2));
        Path orphanFresh = file(UUID.randomUUID() + ".webp", Duration.ofMinutes(5));
        Path unrelatedFile = file("notes.txt", Duration.ofDays(30));

        assertThat(cleanup.cleanOrphans()).isEqualTo(1);
        assertThat(referencedOld).exists();
        assertThat(orphanFresh).exists();
        assertThat(unrelatedFile).exists();
        assertThat(orphanOld).doesNotExist();

        // A second run has nothing left to delete.
        assertThat(cleanup.cleanOrphans()).isZero();
    }

    @Test
    void scheduledCleanupDelegatesToTheSameLogic() throws IOException {
        createFormReferencing(UUID.randomUUID() + ".png");
        Path orphanOld = file(UUID.randomUUID() + ".png", Duration.ofDays(2));

        cleanup.scheduledCleanup();

        assertThat(orphanOld).doesNotExist();
    }

    @Test
    void disabledCleanupAndMissingDirectoryAreNoOps() throws IOException {
        Path orphanOld = file(UUID.randomUUID() + ".png", Duration.ofDays(2));

        PortalProperties disabled = new PortalProperties(properties.admin(), properties.security(),
                new PortalProperties.Upload(UPLOAD_DIR.toString(), false, Duration.ofHours(24)));
        assertThat(new UploadCleanupService(disabled, formService, Clock.systemUTC()).cleanOrphans()).isZero();
        assertThat(orphanOld).exists();

        PortalProperties missingDir = new PortalProperties(properties.admin(), properties.security(),
                new PortalProperties.Upload(UPLOAD_DIR.resolve("does-not-exist").toString(), true,
                        Duration.ofHours(24)));
        assertThat(new UploadCleanupService(missingDir, formService, Clock.systemUTC()).cleanOrphans()).isZero();
    }
}
