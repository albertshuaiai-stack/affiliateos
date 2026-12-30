package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.tracking.application.PostbackIngressService;
import com.affiliateos.backend.tracking.application.PostbackIngressService.IngestResult;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Affiliate postback ingress (4.6 §5.1 #1). Anonymous route authenticated by the
 * path token (never logged / echoed); optional HMAC + timestamp headers
 * (X-AO-Signature / X-AO-Timestamp). Always no-store; responses never include
 * tokens, reasons or payload details.
 */
@RestController
public class PostbackWebhookController {

    private static final String SIGNATURE_HEADER = "X-AO-Signature";
    private static final String TIMESTAMP_HEADER = "X-AO-Timestamp";

    private final PostbackIngressService ingressService;

    public PostbackWebhookController(PostbackIngressService ingressService) {
        this.ingressService = ingressService;
    }

    @GetMapping("/api/v1/webhooks/affiliate/{networkSlug}/{webhookToken}")
    public ResponseEntity<PostbackResponse> handleGet(
            @PathVariable String networkSlug,
            @PathVariable String webhookToken,
            @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
            @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
            HttpServletRequest request
    ) {
        String rawQuery = request.getQueryString();
        if ((rawQuery == null || rawQuery.isBlank()) && !request.getParameterMap().isEmpty()) {
            rawQuery = canonicalQuery(request.getParameterMap());
        }
        IngestResult result = ingressService.ingest(
                networkSlug, webhookToken, null, rawQuery, "application/x-www-form-urlencoded",
                request.getRemoteAddr(), signature, timestamp);
        return noStore(result);
    }

    private static String canonicalQuery(java.util.Map<String, String[]> parameters) {
        StringBuilder builder = new StringBuilder();
        parameters.entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry -> {
                    for (String value : entry.getValue()) {
                        if (builder.length() > 0) {
                            builder.append('&');
                        }
                        builder.append(java.net.URLEncoder.encode(entry.getKey(), java.nio.charset.StandardCharsets.UTF_8))
                                .append('=')
                                .append(java.net.URLEncoder.encode(value == null ? "" : value,
                                        java.nio.charset.StandardCharsets.UTF_8));
                    }
                });
        return builder.toString();
    }

    @PostMapping("/api/v1/webhooks/affiliate/{networkSlug}/{webhookToken}")
    public ResponseEntity<PostbackResponse> handlePost(
            @PathVariable String networkSlug,
            @PathVariable String webhookToken,
            @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
            @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(value = "Content-Type", required = false) String contentType,
            @RequestBody(required = false) byte[] body,
            HttpServletRequest request
    ) {
        IngestResult result = ingressService.ingest(
                networkSlug, webhookToken, body, request.getQueryString(), contentType,
                request.getRemoteAddr(), signature, timestamp);
        return noStore(result);
    }

    private static ResponseEntity<PostbackResponse> noStore(IngestResult result) {
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(new PostbackResponse(result.status()));
    }
}
