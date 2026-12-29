package com.jack.publicform.web;

import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.service.ImageStorage;

@RestController
@RequestMapping(path = "/api/admin/uploads", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminUploadController {

    public record UploadResponse(String url, long size, String contentType) {
    }

    private final ImageStorage storage;
    private final Messages messages;

    public AdminUploadController(ImageStorage storage, Messages messages) {
        this.storage = storage;
        this.messages = messages;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadResponse> upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw ApiException.badRequest(messages.get("api.uploadEmpty"));
        }
        if (file.getSize() > ImageStorage.MAX_BYTES) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, messages.get("api.uploadTooLarge"));
        }
        byte[] bytes = file.getBytes();
        String extension = ImageStorage.detectExtension(bytes);
        if (extension == null) {
            throw ApiException.badRequest(messages.get("api.uploadTypeInvalid"));
        }
        String url = storage.store(bytes, extension);
        String contentType = "jpg".equals(extension) ? "image/jpeg" : "image/" + extension;
        return ResponseEntity.status(HttpStatus.CREATED).body(new UploadResponse(url, bytes.length, contentType));
    }
}
