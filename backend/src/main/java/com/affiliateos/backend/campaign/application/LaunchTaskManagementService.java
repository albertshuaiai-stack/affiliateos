package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.affiliate.api.AffiliateOfferLookup;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.campaign.domain.AdGroup;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.domain.LaunchTask;
import com.affiliateos.backend.campaign.domain.LaunchTaskAction;
import com.affiliateos.backend.campaign.domain.LaunchTaskStatus;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccountStatus;
import com.affiliateos.backend.campaign.infrastructure.AdGroupRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.LaunchTaskRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceAccountRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class LaunchTaskManagementService {

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final CampaignRepository campaignRepository;
    private final AdGroupRepository adGroupRepository;
    private final TrafficSourceAccountRepository accountRepository;
    private final LaunchTaskRepository launchTaskRepository;
    private final AffiliateOfferLookup offerLookup;
    private final LaunchPayloadBuilder payloadBuilder;

    public LaunchTaskManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            CampaignRepository campaignRepository,
            AdGroupRepository adGroupRepository,
            TrafficSourceAccountRepository accountRepository,
            LaunchTaskRepository launchTaskRepository,
            AffiliateOfferLookup offerLookup,
            LaunchPayloadBuilder payloadBuilder
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.campaignRepository = campaignRepository;
        this.adGroupRepository = adGroupRepository;
        this.accountRepository = accountRepository;
        this.launchTaskRepository = launchTaskRepository;
        this.offerLookup = offerLookup;
        this.payloadBuilder = payloadBuilder;
    }

    @Transactional
    public LaunchTaskView createLaunchTask(
            UUID workspaceId,
            UUID actorUserId,
            UUID campaignId,
            String rawAction,
            UUID trafficSourceAccountId,
            UUID adGroupId
    ) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);

        LaunchTaskAction action = parseAction(rawAction);
        if (action != LaunchTaskAction.CREATE_CAMPAIGN) {
            throw new CampaignValidationException("action is not supported in Phase A (only CREATE_CAMPAIGN).");
        }
        Campaign campaign = campaignRepository.findByIdAndWorkspaceIdForUpdate(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() != CampaignStatus.DRAFT) {
            throw new InvalidCampaignStateException();
        }
        if (trafficSourceAccountId == null) {
            throw new CampaignValidationException("trafficSourceAccountId is required.");
        }
        TrafficSourceAccount account = accountRepository
                .findByIdAndWorkspaceIdForUpdate(trafficSourceAccountId, workspaceId)
                .orElseThrow(TrafficSourceAccountNotFoundException::new);
        if (account.getStatus() != TrafficSourceAccountStatus.ACTIVE) {
            throw new CampaignValidationException("traffic source account is revoked.");
        }
        if (adGroupId != null) {
            AdGroup group = adGroupRepository.findByIdAndWorkspaceId(adGroupId, workspaceId)
                    .orElseThrow(AdGroupNotFoundException::new);
            if (!group.getCampaignId().equals(campaignId)) {
                throw new AdGroupNotFoundException();
            }
        }
        AffiliateOfferLookup.OfferSnapshot offer = offerLookup.findOffer(workspaceId, campaign.getOfferId())
                .orElseThrow(CampaignOfferNotFoundException::new);
        List<AdGroup> adGroups = adGroupRepository
                .findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(workspaceId, campaignId);
        Map<String, Object> payload = payloadBuilder.buildCreateCampaignPayload(campaign, adGroups, offer, account);
        String digest = payloadBuilder.digest(payload);
        if (launchTaskRepository.existsByWorkspaceIdAndCampaignIdAndActionAndPayloadDigestAndStatusIn(
                workspaceId, campaignId, action, digest,
                Set.of(LaunchTaskStatus.QUEUED, LaunchTaskStatus.CLAIMED, LaunchTaskStatus.EXECUTING))) {
            throw new CampaignDataConflictException();
        }
        LaunchTask task = LaunchTask.create(
                workspaceId, campaignId, adGroupId, null, account.getTrafficSource(), account.getId(),
                action, payload, digest, actorUserId);
        launchTaskRepository.saveAndFlush(task);
        auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_LAUNCH_TASK_CREATED", "CAMPAIGN",
                campaignId.toString(), Map.of(
                        "campaignId", campaignId.toString(),
                        "action", action.name(),
                        "trafficSourceAccountId", account.getId().toString()));
        return LaunchTaskView.from(task);
    }

    @Transactional(readOnly = true)
    public List<LaunchTaskView> listLaunchTasks(UUID workspaceId, UUID actorUserId, UUID campaignId) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.READ);
        campaignRepository.findByIdAndWorkspaceId(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        Specification<LaunchTask> specification = (root, query, cb) -> {
            List<Predicate> predicates = new java.util.ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            predicates.add(cb.equal(root.get("campaignId"), campaignId));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return launchTaskRepository.findAll(specification,
                        PageRequest.of(0, 100, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))))
                .getContent().stream().map(LaunchTaskView::from).toList();
    }

    private static LaunchTaskAction parseAction(String rawAction) {
        if (rawAction == null || rawAction.isBlank()) {
            throw new CampaignValidationException("action is required.");
        }
        try {
            return LaunchTaskAction.valueOf(rawAction.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException("action is invalid.");
        }
    }
}
