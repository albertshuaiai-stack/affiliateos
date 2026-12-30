package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.affiliate.api.AffiliateNetworkAccountLookup;
import com.affiliateos.backend.affiliate.api.AffiliateNetworkAccountLookup.NetworkAccountSnapshot;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.tracking.application.TrackingViews.WebhookTokenView;
import com.affiliateos.backend.tracking.domain.NetworkAccountWebhook;
import com.affiliateos.backend.tracking.domain.WebhookTokenStatus;
import com.affiliateos.backend.tracking.infrastructure.NetworkAccountWebhookRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Postback token management (4.6 §5.1 #2/#3): create or rotate (token returned
 * once, only the SHA-256 hash is stored; old token invalid immediately) and
 * revoke (hash retained, status is the gate). tracking:manage (OWNER/ADMIN);
 * audit TRACKING_WEBHOOK_TOKEN_CREATED/_ROTATED/_REVOKED with
 * {networkCode, tokenVersion} - never the token.
 */
@Service
public class WebhookTokenManagementService {

    private static final String RESOURCE_TYPE = "NETWORK_ACCOUNT";

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final NetworkAccountWebhookRepository webhookRepository;
    private final AffiliateNetworkAccountLookup networkAccounts;
    private final Clock clock;

    public WebhookTokenManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            NetworkAccountWebhookRepository webhookRepository,
            AffiliateNetworkAccountLookup networkAccounts,
            Clock clock
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.webhookRepository = webhookRepository;
        this.networkAccounts = networkAccounts;
        this.clock = clock;
    }

    @Transactional
    public WebhookTokenView createOrRotate(UUID workspaceId, UUID actorUserId, UUID accountId) {
        Instant now = clock.instant();
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, TrackingPermissions.MANAGE);
        NetworkAccountSnapshot account = networkAccounts.findById(workspaceId, accountId)
                .orElseThrow(NetworkAccountNotFoundException::new);
        String token = TrackingTokens.generate();
        Optional<NetworkAccountWebhook> existing =
                webhookRepository.findByAccountIdAndWorkspaceIdForUpdate(accountId, workspaceId);
        if (existing.isEmpty()) {
            NetworkAccountWebhook created = NetworkAccountWebhook.create(
                    workspaceId, accountId, TrackingHashes.sha256Hex(token), actorUserId, now);
            webhookRepository.saveAndFlush(created);
            auditLogService.recordSuccess(actorUserId, workspaceId, "TRACKING_WEBHOOK_TOKEN_CREATED",
                    RESOURCE_TYPE, accountId.toString(), metadata(account.networkCode(), created.getTokenVersion()));
            return view(account, token, created.getTokenVersion());
        }
        NetworkAccountWebhook webhook = existing.get();
        try {
            webhook.rotateToken(TrackingHashes.sha256Hex(token), now);
        } catch (IllegalStateException exception) {
            throw new InvalidWebhookTokenStateException();
        }
        webhookRepository.saveAndFlush(webhook);
        auditLogService.recordSuccess(actorUserId, workspaceId, "TRACKING_WEBHOOK_TOKEN_ROTATED",
                RESOURCE_TYPE, accountId.toString(), metadata(account.networkCode(), webhook.getTokenVersion()));
        return view(account, token, webhook.getTokenVersion());
    }

    @Transactional
    public void revoke(UUID workspaceId, UUID actorUserId, UUID accountId) {
        Instant now = clock.instant();
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, TrackingPermissions.MANAGE);
        NetworkAccountSnapshot account = networkAccounts.findById(workspaceId, accountId)
                .orElseThrow(NetworkAccountNotFoundException::new);
        NetworkAccountWebhook webhook = webhookRepository.findByAccountIdAndWorkspaceIdForUpdate(accountId, workspaceId)
                .orElseThrow(WebhookTokenNotFoundException::new);
        if (webhook.getStatus() == WebhookTokenStatus.REVOKED) {
            return;
        }
        webhook.revoke(now);
        webhookRepository.saveAndFlush(webhook);
        auditLogService.recordSuccess(actorUserId, workspaceId, "TRACKING_WEBHOOK_TOKEN_REVOKED",
                RESOURCE_TYPE, accountId.toString(), metadata(account.networkCode(), webhook.getTokenVersion()));
    }

    private static WebhookTokenView view(NetworkAccountSnapshot account, String token, int tokenVersion) {
        String code = account.networkCode() == null ? "unknown" : account.networkCode();
        String path = "/api/v1/webhooks/affiliate/" + code.toLowerCase(Locale.ROOT) + "/" + token;
        return new WebhookTokenView(account.networkAccountId(), code, token, tokenVersion, path);
    }

    private static Map<String, Object> metadata(String networkCode, int tokenVersion) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("networkCode", networkCode == null ? "" : networkCode);
        metadata.put("tokenVersion", tokenVersion);
        return metadata;
    }
}
