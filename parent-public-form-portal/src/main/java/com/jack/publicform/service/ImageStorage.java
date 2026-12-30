package com.jack.publicform.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.jack.publicform.config.PortalProperties;
import com.jack.publicform.form.FormPatterns;

/**
 * Stores uploaded title images as original bytes on local disk under {@code portal.upload.dir}.
 * Files are named with a server-generated UUID plus the extension detected from magic bytes,
 * so client-supplied names never reach the file system.
 */
@Component
public class ImageStorage {

    private static final Logger log = LoggerFactory.getLogger(ImageStorage.class);

    public static final long MAX_BYTES = 5L * 1024 * 1024;

    private final Path dir;

    public ImageStorage(PortalProperties properties) {
        this.dir = Path.of(properties.upload().dir()).toAbsolutePath().normalize();
    }

    public String store(byte[] data, String extension) throws IOException {
        Files.createDirectories(dir);
        String name = UUID.randomUUID() + "." + extension;
        Files.write(dir.resolve(name), data, StandardOpenOption.CREATE_NEW);
        return FormPatterns.UPLOAD_URL_PREFIX + name;
    }

    public Optional<StoredImage> load(String name) {
        if (name == null || !FormPatterns.UPLOAD_FILE_PATTERN.matcher(name).matches()) {
            return Optional.empty();
        }
        Path file = dir.resolve(name);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            String extension = name.substring(name.lastIndexOf('.') + 1);
            String contentType = switch (extension) {
                case "png" -> "image/png";
                case "jpg" -> "image/jpeg";
                default -> "image/webp";
            };
            return Optional.of(new StoredImage(file, contentType, Files.size(file)));
        } catch (IOException e) {
            log.warn("Failed to read uploaded image {}", file.getFileName(), e);
            return Optional.empty();
        }
    }

    public static String detectExtension(byte[] data) {
        if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 0x50 && data[2] == 0x4E && data[3] == 0x47
                && data[4] == 0x0D && data[5] == 0x0A && data[6] == 0x1A && data[7] == 0x0A) {
            return "png";
        }
        if (data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "webp";
        }
        return null;
    }

    public record StoredImage(Path path, String contentType, long size) {
    }
}
