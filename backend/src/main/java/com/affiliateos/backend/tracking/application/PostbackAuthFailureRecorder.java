package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.tracking.domain.WebhookAuthResult;
import com.affiliateos.backend.tracking.domain.WebhookEvent;
import com.affiliateos.backend.tracking.domain.WebhookProcessingStatus;
import com.affiliateos.backend.tracking.domain.WebhookSourceType;
import com.affiliateos.backend.tracking.infrastructure.WebhookEventRepository;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Records auth failures (bad signature / replay) in their own transaction so the
 * metadata survives the generic 401 response. The payload is never stored
 * (WebhookEvent.create drops it for non-OK auth results).
 */
@Component
public class PostbackAuthFailureRecorder {

    private final WebhookEventRepository webhookEventRepository;

    public PostbackAuthFailureRecorder(WebhookEventRepository webhookEventRepository) {
        this.webhookEventRepository = webhookEventRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
            UUID workspaceId,
            UUID networkAccountId,
            String fingerprint,
            WebhookAuthResult authResult,
            String contentType,
            String remoteIp,
            Instant now
    ) {
        // auth failures keep metadata only (no raw payload) and must NOT occupy the content
        // fingerprint: a later legitimate request with the same body must not be a duplicate.
        String syntheticFingerprint = TrackingHashes.sha256Hex(
                authResult.name() + ":" + now.toEpochMilli() + ":" + UUID.randomUUID() + ":" + fingerprint);
        webhookEventRepository.saveAndFlush(WebhookEvent.create(
                workspaceId, networkAccountId, WebhookSourceType.AFFILIATE_POSTBACK, syntheticFingerprint,
                authResult, WebhookProcessingStatus.FAILED, contentType, remoteIp, null, now));
    }
}
