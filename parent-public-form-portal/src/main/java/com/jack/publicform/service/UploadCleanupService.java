package com.jack.publicform.service;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.jack.publicform.config.PortalProperties;
import com.jack.publicform.form.FormPatterns;

/**
 * Deletes uploaded images that are no longer referenced by any form schema once they are older
 * than {@code portal.upload.orphan-retention} (for example an image uploaded in the builder whose
 * form was never saved).
 */
@Service
public class UploadCleanupService {

    private static final Logger log = LoggerFactory.getLogger(UploadCleanupService.class);
    private static final Pattern UPLOAD_REFERENCE = Pattern.compile(
            FormPatterns.UPLOAD_URL_PREFIX + "(" + FormPatterns.UPLOAD_FILE + ")");

    private final PortalProperties properties;
    private final FormService forms;
    private final Clock clock;

    public UploadCleanupService(PortalProperties properties, FormService forms, Clock clock) {
        this.properties = properties;
        this.forms = forms;
        this.clock = clock;
    }

    @Scheduled(cron = "${portal.upload.cleanup-cron:0 30 3 * * *}")
    public void scheduledCleanup() {
        cleanOrphans();
    }

    /**
     * Scans the upload directory and deletes unreferenced files older than the retention period.
     *
     * @return number of deleted files
     */
    public int cleanOrphans() {
        PortalProperties.Upload upload = properties.upload();
        if (!upload.cleanupEnabled()) {
            return 0;
        }
        Path dir = Path.of(upload.dir()).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        Set<String> referenced = referencedFiles();
        long cutoff = clock.millis() - upload.orphanRetention().toMillis();
        int deleted = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path file : files) {
                String name = Objects.requireNonNull(file.getFileName(), "directory entry").toString();
                if (!FormPatterns.UPLOAD_FILE_PATTERN.matcher(name).matches() || referenced.contains(name)
                        || !Files.isRegularFile(file)) {
                    continue;
                }
                try {
                    if (Files.getLastModifiedTime(file).toMillis() < cutoff) {
                        Files.delete(file);
                        deleted++;
                    }
                } catch (IOException e) {
                    log.warn("Failed to delete orphan upload {}", name, e);
                }
            }
        } catch (IOException e) {
            log.warn("Failed to scan upload directory {}", dir, e);
            return deleted;
        }
        if (deleted > 0) {
            log.info("Removed {} orphan upload file(s) older than {}", deleted, upload.orphanRetention());
        }
        return deleted;
    }

    private Set<String> referencedFiles() {
        Set<String> names = new HashSet<>();
        for (String schemaJson : forms.allSchemaJson()) {
            Matcher matcher = UPLOAD_REFERENCE.matcher(schemaJson);
            while (matcher.find()) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }
}
