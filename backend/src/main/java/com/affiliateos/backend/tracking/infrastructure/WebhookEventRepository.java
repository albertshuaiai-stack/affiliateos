package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.WebhookEvent;
import com.affiliateos.backend.tracking.domain.WebhookProcessingStatus;
import com.affiliateos.backend.tracking.domain.WebhookSourceType;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Scoped-only repository: workspace-scoped queries only. */
public interface WebhookEventRepository extends Repository<WebhookEvent, UUID> {

    WebhookEvent save(WebhookEvent event);

    WebhookEvent saveAndFlush(WebhookEvent event);

    Optional<WebhookEvent> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from WebhookEvent e where e.id = :id and e.workspaceId = :workspaceId")
    Optional<WebhookEvent> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndNetworkAccountIdAndSourceTypeAndEventFingerprint(
            UUID workspaceId, UUID networkAccountId, WebhookSourceType sourceType, String eventFingerprint);

    List<WebhookEvent> findAllByWorkspaceIdAndNetworkAccountIdAndProcessingStatusOrderByReceivedAtDesc(
            UUID workspaceId, UUID networkAccountId, WebhookProcessingStatus processingStatus, Pageable pageable);

    List<WebhookEvent> findAllByWorkspaceIdOrderByReceivedAtDesc(UUID workspaceId, Pageable pageable);
}
