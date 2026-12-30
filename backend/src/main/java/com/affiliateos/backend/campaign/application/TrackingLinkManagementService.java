package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.affiliate.api.AffiliateOfferLookup;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.domain.Placement;
import com.affiliateos.backend.campaign.domain.TrackingLink;
import com.affiliateos.backend.campaign.domain.TrackingLinkStatus;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.PlacementRepository;
import com.affiliateos.backend.campaign.infrastructure.TrackingLinkRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class TrackingLinkManagementService {

    private static final String RESOURCE_TYPE = "TRACKING_LINK";
    private static final String SHORT_CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final CampaignRepository campaignRepository;
    private final PlacementRepository placementRepository;
    private final TrackingLinkRepository trackingLinkRepository;
    private final TrafficSourceRepository trafficSourceRepository;
    private final AffiliateOfferLookup offerLookup;

    public TrackingLinkManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            CampaignRepository campaignRepository,
            PlacementRepository placementRepository,
            TrackingLinkRepository trackingLinkRepository,
            TrafficSourceRepository trafficSourceRepository,
            AffiliateOfferLookup offerLookup
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.campaignRepository = campaignRepository;
        this.placementRepository = placementRepository;
        this.trackingLinkRepository = trackingLinkRepository;
        this.trafficSourceRepository = trafficSourceRepository;
        this.offerLookup = offerLookup;
    }

    @Transactional
    public TrackingLinkView createTrackingLink(
            UUID workspaceId,
            UUID actorUserId,
            UUID campaignId,
            String destinationUrl,
            UUID placementId,
            UUID trafficSourceId,
            String utmSource,
            String utmMedium,
            String utmCampaign,
            String utmContent,
            String utmTerm
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        Campaign campaign = campaignRepository.findByIdAndWorkspaceIdForUpdate(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() == CampaignStatus.ARCHIVED) {
            throw new InvalidCampaignStateException();
        }
        AffiliateOfferLookup.OfferSnapshot offer = offerLookup.findOffer(workspaceId, campaign.getOfferId())
                .orElseThrow(CampaignOfferNotFoundException::new);
        validateDestination(destinationUrl, offer);
        if (placementId != null) {
            Placement placement = placementRepository.findByIdAndWorkspaceId(placementId, workspaceId)
                    .orElseThrow(PlacementNotFoundException::new);
            if (!placement.getCampaignId().equals(campaignId)) {
                throw new PlacementNotFoundException();
            }
        }
        if (trafficSourceId != null) {
            trafficSourceRepository.findById(trafficSourceId)
                    .orElseThrow(TrafficSourceNotFoundException::new);
        }
        TrackingLink link;
        try {
            link = TrackingLink.create(
                    workspaceId, campaignId, campaign.getOfferId(), placementId, trafficSourceId,
                    destinationUrl, utmSource, utmMedium, utmCampaign, utmContent, utmTerm,
                    generateShortCode(), actorUserId);
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        trackingLinkRepository.saveAndFlush(link);
        auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_TRACKING_LINK_CREATED", RESOURCE_TYPE,
                link.getId().toString(), Map.of("campaignId", campaignId.toString(), "shortCode", link.getShortCode()));
        return TrackingLinkView.from(link);
    }

    @Transactional
    public TrackingLinkView updateTrackingLink(
            UUID workspaceId,
            UUID actorUserId,
            UUID linkId,
            String destinationUrl,
            String utmSource,
            String utmMedium,
            String utmCampaign,
            String utmContent,
            String utmTerm,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        TrackingLink link = trackingLinkRepository.findByIdAndWorkspaceIdForUpdate(linkId, workspaceId)
                .orElseThrow(TrackingLinkNotFoundException::new);
        if (link.getStatus() == TrackingLinkStatus.ARCHIVED) {
            throw new InvalidTrackingLinkStateException();
        }
        if (destinationUrl != null) {
            Campaign campaign = campaignRepository.findByIdAndWorkspaceId(link.getCampaignId(), workspaceId)
                    .orElseThrow(CampaignNotFoundException::new);
            AffiliateOfferLookup.OfferSnapshot offer = offerLookup.findOffer(workspaceId, campaign.getOfferId())
                    .orElseThrow(CampaignOfferNotFoundException::new);
            validateDestination(destinationUrl, offer);
        }
        TrackingLinkStatus nextStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                nextStatus = TrackingLinkStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new CampaignValidationException("status is invalid.");
            }
        }
        String beforeDestination = link.getDestinationUrl();
        String beforeSource = link.getUtmSource();
        String beforeMedium = link.getUtmMedium();
        String beforeCampaign = link.getUtmCampaign();
        String beforeContent = link.getUtmContent();
        String beforeTerm = link.getUtmTerm();
        TrackingLinkStatus beforeStatus = link.getStatus();
        try {
            link.update(destinationUrl, utmSource, utmMedium, utmCampaign, utmContent, utmTerm, null);
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        List<String> changes = new ArrayList<>();
        if (!Objects.equals(beforeDestination, link.getDestinationUrl())) {
            changes.add("destination_url");
        }
        if (!Objects.equals(beforeSource, link.getUtmSource())) {
            changes.add("utm_source");
        }
        if (!Objects.equals(beforeMedium, link.getUtmMedium())) {
            changes.add("utm_medium");
        }
        if (!Objects.equals(beforeCampaign, link.getUtmCampaign())) {
            changes.add("utm_campaign");
        }
        if (!Objects.equals(beforeContent, link.getUtmContent())) {
            changes.add("utm_content");
        }
        if (!Objects.equals(beforeTerm, link.getUtmTerm())) {
            changes.add("utm_term");
        }
        if (nextStatus != null && nextStatus != link.getStatus()) {
            try {
                link.changeStatus(nextStatus);
            } catch (IllegalStateException exception) {
                throw new InvalidTrackingLinkStateException();
            }
            changes.add("status");
        }
        if (changes.isEmpty()) {
            return TrackingLinkView.from(link);
        }
        trackingLinkRepository.saveAndFlush(link);
        if (changes.equals(List.of("status")) && link.getStatus() == TrackingLinkStatus.DISABLED) {
            auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_TRACKING_LINK_DISABLED", RESOURCE_TYPE,
                    linkId.toString(), Map.of("campaignId", link.getCampaignId().toString()));
        } else {
            auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_TRACKING_LINK_UPDATED", RESOURCE_TYPE,
                    linkId.toString(), Map.of("campaignId", link.getCampaignId().toString(),
                            "shortCode", link.getShortCode(), "changes", changes));
        }
        return TrackingLinkView.from(link);
    }

    @Transactional(readOnly = true)
    public List<TrackingLinkView> listTrackingLinks(UUID workspaceId, UUID actorUserId, UUID campaignId) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.READ);
        campaignRepository.findByIdAndWorkspaceId(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        return trackingLinkRepository
                .findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(workspaceId, campaignId)
                .stream().map(TrackingLinkView::from).toList();
    }

    /**
     * Anonymous short-link resolution (v1: no click recording): only redirects to
     * the stored destination of an ACTIVE link; unknown/disabled/archived -> 404.
     */
    @Transactional(readOnly = true)
    public String resolveShortLink(String shortCode) {
        if (shortCode == null || shortCode.isBlank()) {
            throw new TrackingLinkNotFoundException();
        }
        TrackingLink link = trackingLinkRepository.findByShortCode(shortCode.trim())
                .filter(candidate -> candidate.getStatus() == TrackingLinkStatus.ACTIVE)
                .orElseThrow(TrackingLinkNotFoundException::new);
        return TrackingLinkView.buildFinalUrl(link);
    }

    private String generateShortCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder builder = new StringBuilder(10);
            for (int i = 0; i < 10; i++) {
                builder.append(SHORT_CODE_CHARS.charAt(RANDOM.nextInt(SHORT_CODE_CHARS.length())));
            }
            String candidate = builder.toString();
            if (!trackingLinkRepository.existsByShortCode(candidate)) {
                return candidate;
            }
        }
        throw new CampaignDataConflictException();
    }

    private static void validateDestination(
            String destinationUrl,
            AffiliateOfferLookup.OfferSnapshot offer
    ) {
        if (destinationUrl == null || destinationUrl.isBlank()) {
            throw new CampaignValidationException("destinationUrl is required.");
        }
        String lower = destinationUrl.trim().toLowerCase(Locale.ROOT);
        if (!lower.matches("^https?://.*")) {
            throw new CampaignValidationException("destinationUrl must be http(s).");
        }
        if (lower.contains("subid=") || lower.contains("sub2id=") || lower.contains("gclid")
                || lower.contains("irclickid")) {
            throw new CampaignValidationException(
                    "destinationUrl must not contain subid, click ids or gclid; those are appended by the tracking template.");
        }
        java.net.URI uri;
        try {
            uri = java.net.URI.create(destinationUrl.trim());
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException("destinationUrl is invalid.");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        java.util.Set<String> allowedHosts = new java.util.HashSet<>();
        addHost(allowedHosts, offer.landingUrl());
        addHost(allowedHosts, offer.trackingUrl());
        if (host.isEmpty() || !allowedHosts.contains(host)) {
            throw new CampaignValidationException(
                    "destinationUrl host must belong to the offer's landing or tracking domain.");
        }
    }

    private static void addHost(java.util.Set<String> hosts, String url) {
        if (url == null || url.isBlank()) {
            return;
        }
        try {
            java.net.URI uri = java.net.URI.create(url.trim());
            if (uri.getHost() != null) {
                hosts.add(uri.getHost().toLowerCase(Locale.ROOT));
            }
        } catch (RuntimeException ignored) {
            // invalid stored offer URL -> simply not an allowed host
        }
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
