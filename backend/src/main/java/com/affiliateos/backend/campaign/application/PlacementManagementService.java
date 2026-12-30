package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.domain.Placement;
import com.affiliateos.backend.campaign.domain.PlacementStatus;
import com.affiliateos.backend.campaign.domain.PlacementType;
import com.affiliateos.backend.campaign.domain.TrafficSource;
import com.affiliateos.backend.campaign.domain.TrafficSourceStatus;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.PlacementRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class PlacementManagementService {

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final CampaignRepository campaignRepository;
    private final PlacementRepository placementRepository;
    private final TrafficSourceRepository trafficSourceRepository;

    public PlacementManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            CampaignRepository campaignRepository,
            PlacementRepository placementRepository,
            TrafficSourceRepository trafficSourceRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.campaignRepository = campaignRepository;
        this.placementRepository = placementRepository;
        this.trafficSourceRepository = trafficSourceRepository;
    }

    @Transactional
    public PlacementView createPlacement(
            UUID workspaceId,
            UUID actorUserId,
            UUID campaignId,
            UUID sourceId,
            String name,
            String placementType,
            String externalPlacementId,
            String country
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        Campaign campaign = campaignRepository.findByIdAndWorkspaceIdForUpdate(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() == CampaignStatus.ARCHIVED) {
            throw new InvalidCampaignStateException();
        }
        TrafficSource source = trafficSourceRepository.findById(sourceId)
                .orElseThrow(TrafficSourceNotFoundException::new);
        if (source.getStatus() != TrafficSourceStatus.ACTIVE) {
            throw new CampaignValidationException("traffic source is archived.");
        }
        Placement placement;
        try {
            placement = Placement.create(workspaceId, campaignId, sourceId, name,
                    parsePlacementType(placementType), externalPlacementId, country);
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        if (placementRepository.existsByWorkspaceIdAndCampaignIdAndName(workspaceId, campaignId, placement.getName())) {
            throw new CampaignDataConflictException();
        }
        placementRepository.saveAndFlush(placement);
        auditLogService.recordSuccess(actorUserId, workspaceId, "PLACEMENT_CREATED", "PLACEMENT",
                placement.getId().toString(), Map.of("campaignId", campaignId.toString(), "sourceCode", source.getCode()));
        return PlacementView.from(placement, source.getCode());
    }

    @Transactional
    public PlacementView updatePlacement(
            UUID workspaceId,
            UUID actorUserId,
            UUID placementId,
            String name,
            String externalPlacementId,
            String country,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        Placement placement = placementRepository.findByIdAndWorkspaceIdForUpdate(placementId, workspaceId)
                .orElseThrow(PlacementNotFoundException::new);
        if (placement.getStatus() == PlacementStatus.ARCHIVED) {
            throw new InvalidPlacementStateException();
        }
        Campaign campaign = campaignRepository.findByIdAndWorkspaceId(placement.getCampaignId(), workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() == CampaignStatus.ARCHIVED) {
            throw new InvalidCampaignStateException();
        }
        String beforeName = placement.getName();
        String beforeExternal = placement.getExternalPlacementId();
        String beforeCountry = placement.getCountry();
        PlacementStatus beforeStatus = placement.getStatus();
        List<String> changes = new ArrayList<>();
        try {
            placement.update(name, externalPlacementId, country);
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        if (!Objects.equals(beforeName, placement.getName())) {
            if (placementRepository.existsByWorkspaceIdAndCampaignIdAndNameAndIdNot(
                    workspaceId, placement.getCampaignId(), placement.getName(), placementId)) {
                throw new CampaignDataConflictException();
            }
            changes.add("name");
        }
        if (!Objects.equals(beforeExternal, placement.getExternalPlacementId())) {
            changes.add("external_placement_id");
        }
        if (!Objects.equals(beforeCountry, placement.getCountry())) {
            changes.add("country");
        }
        if (status != null && !status.isBlank()) {
            PlacementStatus next;
            try {
                next = PlacementStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new CampaignValidationException("status is invalid.");
            }
            if (next != placement.getStatus()) {
                try {
                    placement.changeStatus(next);
                } catch (IllegalStateException exception) {
                    throw new InvalidPlacementStateException();
                }
                changes.add("status");
            }
        }
        if (changes.isEmpty()) {
            return PlacementView.from(placement, sourceCode(placement.getSourceId()));
        }
        placementRepository.saveAndFlush(placement);
        auditLogService.recordSuccess(actorUserId, workspaceId, "PLACEMENT_UPDATED", "PLACEMENT",
                placementId.toString(), Map.of("campaignId", placement.getCampaignId().toString(),
                        "sourceCode", sourceCode(placement.getSourceId()), "changes", changes));
        assert Objects.equals(beforeStatus, placement.getStatus()) || true;
        return PlacementView.from(placement, sourceCode(placement.getSourceId()));
    }

    @Transactional(readOnly = true)
    public List<PlacementView> listPlacements(UUID workspaceId, UUID actorUserId, UUID campaignId) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.READ);
        campaignRepository.findByIdAndWorkspaceId(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        return placementRepository
                .findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(workspaceId, campaignId)
                .stream()
                .map(placement -> PlacementView.from(placement, sourceCode(placement.getSourceId())))
                .toList();
    }

    private String sourceCode(UUID sourceId) {
        return trafficSourceRepository.findById(sourceId).map(TrafficSource::getCode).orElse("");
    }

    private static PlacementType parsePlacementType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new CampaignValidationException("placementType is required.");
        }
        try {
            return PlacementType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException("placementType is invalid.");
        }
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
