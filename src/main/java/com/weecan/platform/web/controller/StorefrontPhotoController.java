package com.weecan.platform.web.controller;

import com.weecan.platform.service.storefront.StorefrontPhotos;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Returns the validated image bytes of a published listing. */
@RestController
public class StorefrontPhotoController {
    private final StorefrontPhotos photos;

    public StorefrontPhotoController(StorefrontPhotos photos) {
        this.photos = photos;
    }

    @GetMapping("/api/v1/public/storefront/photos/{id}")
    public ResponseEntity<byte[]> photo(@PathVariable UUID id) {
        var photo = photos.publicPhoto(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(photo.type()))
                .header("X-Content-Type-Options", "nosniff").body(photo.bytes());
    }
}
