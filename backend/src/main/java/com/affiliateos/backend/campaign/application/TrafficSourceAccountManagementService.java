package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.campaign.domain.TrafficSource;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccountStatus;
import com.affiliateos.backend.campaign.domain.TrafficSourceStatus;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceAccountRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class TrafficSourceAccountManagementService {

    private static final String RESOURCE_TYPE = "TRAFFIC_SOURCE_ACCOUNT";

    public record AccountWithToken(TrafficSourceAccountView account, String token) {
    }

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final TrafficSourceAccountRepository accountRepository;
    private final TrafficSourceRepository trafficSourceRepository;

    public TrafficSourceAccountManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            TrafficSourceAccountRepository accountRepository,
            TrafficSourceRepository trafficSourceRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.accountRepository = accountRepository;
        this.trafficSourceRepository = trafficSourceRepository;
    }

    @Transactional
    public AccountWithToken createAccount(
            UUID workspaceId,
            UUID actorUserId,
            String trafficSourceCode,
            String externalAccountId,
            String name,
            String currency,
            String timezone
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        String sourceCode = trafficSourceCode == null || trafficSourceCode.isBlank()
                ? "GOOGLE_ADS"
                : trafficSourceCode.trim().toUpperCase(Locale.ROOT);
        TrafficSource trafficSource = trafficSourceRepository.findByCode(sourceCode)
                .orElseThrow(TrafficSourceNotFoundException::new);
        if (trafficSource.getStatus() != TrafficSourceStatus.ACTIVE) {
            throw new CampaignValidationException("traffic source is archived.");
        }
        String token = IntegrationTokens.generate();
        TrafficSourceAccount account;
        try {
            account = TrafficSourceAccount.create(
                    workspaceId, sourceCode, externalAccountId, name, currency, timezone,
                    IntegrationTokens.hash(token), actorUserId);
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        String duplicateCheck = account.getExternalAccountId();
        if (accountRepository.findByWorkspaceIdAndTrafficSourceAndExternalAccountId(
                workspaceId, sourceCode, duplicateCheck).isPresent()) {
            throw new CampaignDataConflictException();
        }
        accountRepository.saveAndFlush(account);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("trafficSource", sourceCode);
        metadata.put("externalAccountId", account.getExternalAccountId());
        auditLogService.recordSuccess(actorUserId, workspaceId, "TRAFFIC_SOURCE_ACCOUNT_CREATED",
                RESOURCE_TYPE, account.getId().toString(), metadata);
        return new AccountWithToken(TrafficSourceAccountView.from(account), token);
    }

    @Transactional
    public AccountWithToken rotateToken(UUID workspaceId, UUID actorUserId, UUID accountId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        TrafficSourceAccount account = accountRepository.findByIdAndWorkspaceIdForUpdate(accountId, workspaceId)
                .orElseThrow(TrafficSourceAccountNotFoundException::new);
        String token = IntegrationTokens.generate();
        try {
            account.rotateToken(IntegrationTokens.hash(token));
        } catch (IllegalStateException exception) {
            throw new InvalidTrafficSourceAccountStateException();
        }
        accountRepository.saveAndFlush(account);
        auditLogService.recordSuccess(actorUserId, workspaceId, "TRAFFIC_SOURCE_ACCOUNT_TOKEN_ROTATED",
                RESOURCE_TYPE, accountId.toString(),
                Map.of("externalAccountId", account.getExternalAccountId(), "tokenVersion", account.getTokenVersion()));
        return new AccountWithToken(TrafficSourceAccountView.from(account), token);
    }

    @Transactional
    public TrafficSourceAccountView revoke(UUID workspaceId, UUID actorUserId, UUID accountId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        TrafficSourceAccount account = accountRepository.findByIdAndWorkspaceIdForUpdate(accountId, workspaceId)
                .orElseThrow(TrafficSourceAccountNotFoundException::new);
        boolean alreadyRevoked = account.getStatus() == TrafficSourceAccountStatus.REVOKED;
        account.revoke();
        if (!alreadyRevoked) {
            accountRepository.saveAndFlush(account);
            auditLogService.recordSuccess(actorUserId, workspaceId, "TRAFFIC_SOURCE_ACCOUNT_REVOKED",
                    RESOURCE_TYPE, accountId.toString(),
                    Map.of("externalAccountId", account.getExternalAccountId()));
        }
        return TrafficSourceAccountView.from(account);
    }

    @Transactional(readOnly = true)
    public List<TrafficSourceAccountView> listAccounts(UUID workspaceId, UUID actorUserId) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        return accountRepository.findAllByWorkspaceIdOrderByCreatedAtAsc(workspaceId).stream()
                .map(TrafficSourceAccountView::from).toList();
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
