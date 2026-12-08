package com.cinema.core.media;

import com.cinema.core.security.Access;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
class MediaController {

    private final MediaService media;

    MediaController(MediaService media) {
        this.media = media;
    }

    @PostMapping("/api/v1/core/admin/media")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> upload(@RequestParam("file") MultipartFile file) throws IOException {
        UUID id = media.store(file.getContentType(), file.getBytes());
        return Map.of("id", id, "url", "/api/v1/core/public/media/" + id);
    }

    @GetMapping("/api/v1/core/public/media/{id}")
    ResponseEntity<byte[]> get(@PathVariable UUID id) {
        var stored = media.load(id).orElseThrow(Access::notFound);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(stored.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .body(stored.bytes());
    }
}
