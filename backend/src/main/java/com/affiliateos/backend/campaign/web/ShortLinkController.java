package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.TrackingLinkManagementService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Anonymous short-link redirect (v1: 302 only, no click recording; no open
 * redirect - only the stored destination of an ACTIVE tracking link is used).
 */
@RestController
public class ShortLinkController {

    private final TrackingLinkManagementService service;

    public ShortLinkController(TrackingLinkManagementService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/t/{shortCode}")
    public ResponseEntity<Void> redirect(@PathVariable String shortCode) {
        String location = service.resolveShortLink(shortCode);
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(location))
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }
}
