package com.jack.publicform.web;

import java.time.Duration;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import com.jack.publicform.service.ImageStorage;

@Controller
public class UploadController {

    private final ImageStorage storage;

    public UploadController(ImageStorage storage) {
        this.storage = storage;
    }

    @GetMapping("/uploads/{name}")
    public ResponseEntity<Resource> serve(@PathVariable String name) {
        return storage.load(name)
                .map(image -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(image.contentType()))
                        .contentLength(image.size())
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                        .body((Resource) new FileSystemResource(image.path())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
