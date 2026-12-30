package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.affiliate.api.AffiliateOfferLookup;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.domain.TrafficSource;
import com.affiliateos.backend.campaign.infrastructure.CampaignAdMappingRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignTagRepository;
import com.affiliateos.backend.campaign.infrastructure.AdGroupRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class CampaignQueryService {

    private final CampaignRepository campaignRepository;
    private final CampaignTagRepository tagRepository;
    private final AdGroupRepository adGroupRepository;
    private final CampaignAdMappingRepository mappingRepository;
    private final TrafficSourceRepository trafficSourceRepository;
    private final AffiliateOfferLookup offerLookup;
    private final WorkspaceAuthorizationService authorizationService;

    public CampaignQueryService(
            CampaignRepository campaignRepository,
            CampaignTagRepository tagRepository,
            AdGroupRepository adGroupRepository,
            CampaignAdMappingRepository mappingRepository,
            TrafficSourceRepository trafficSourceRepository,
            AffiliateOfferLookup offerLookup,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.campaignRepository = campaignRepository;
        this.tagRepository = tagRepository;
        this.adGroupRepository = adGroupRepository;
        this.mappingRepository = mappingRepository;
        this.trafficSourceRepository = trafficSourceRepository;
        this.offerLookup = offerLookup;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<CampaignView> listCampaigns(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            UUID offerId,
            String status,
            String country,
            String tag,
            String googleAdsCustomerId,
            boolean includeArchived
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.READ);
        validatePagination(page, size);
        if (includeArchived
                && !authorizationService.hasPermission(actorUserId, workspaceId, CampaignPermissions.MANAGE)) {
            throw new WorkspaceAccessDeniedException();
        }
        CampaignStatus statusFilter = parseStatus(status);
        String countryFilter = normalizeCountry(country);
        String tagFilter = tag == null || tag.isBlank() ? null : tag.trim().toLowerCase(Locale.ROOT);
        String customerFilter = googleAdsCustomerId == null || googleAdsCustomerId.isBlank()
                ? null
                : googleAdsCustomerId.trim().replace("-", "");

        Specification<Campaign> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (offerId != null) {
                predicates.add(cb.equal(root.get("offerId"), offerId));
            }
            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("status"), statusFilter));
            }
            if (countryFilter != null) {
                predicates.add(cb.equal(root.get("country"), countryFilter));
            }
            if (!includeArchived) {
                predicates.add(cb.notEqual(root.get("status"), CampaignStatus.ARCHIVED));
            }
            if (tagFilter != null) {
                Subquery<UUID> sub = query.subquery(UUID.class);
                var tagRoot = sub.from(com.affiliateos.backend.campaign.domain.CampaignTag.class);
                sub.select(tagRoot.get("id"))
                        .where(cb.equal(tagRoot.get("campaignId"), root.get("id")),
                                cb.equal(tagRoot.get("tag"), tagFilter));
                predicates.add(cb.exists(sub));
            }
            if (customerFilter != null) {
                Subquery<UUID> sub = query.subquery(UUID.class);
                var mappingRoot = sub.from(com.affiliateos.backend.campaign.domain.CampaignAdMapping.class);
                sub.select(mappingRoot.get("id"))
                        .where(cb.equal(mappingRoot.get("campaignId"), root.get("id")),
                                cb.equal(mappingRoot.get("externalAccountId"), customerFilter));
                predicates.add(cb.exists(sub));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Pageable pageable = PageRequest.of(
                page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        return campaignRepository.findAll(specification, pageable)
                .map(campaign -> toView(workspaceId, campaign));
    }

    @Transactional(readOnly = true)
    public CampaignDetailView getCampaign(UUID workspaceId, UUID actorUserId, UUID campaignId) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.READ);
        Campaign campaign = campaignRepository.findByIdAndWorkspaceId(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        OfferSummaryView offer = offerLookup.findOffer(workspaceId, campaign.getOfferId())
                .map(OfferSummaryView::from)
                .orElse(null);
        List<MappingView> mappings = mappingRepository
                .findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(workspaceId, campaignId)
                .stream().map(MappingView::from).toList();
        return new CampaignDetailView(toView(workspaceId, campaign), offer, mappings);
    }

    @Transactional(readOnly = true)
    public List<AdGroupView> listAdGroups(UUID workspaceId, UUID actorUserId, UUID campaignId) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.READ);
        campaignRepository.findByIdAndWorkspaceId(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        return adGroupRepository.findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(workspaceId, campaignId)
                .stream().map(AdGroupView::from).toList();
    }

    CampaignView toView(UUID workspaceId, Campaign campaign) {
        String trafficSourceCode = trafficSourceRepository.findById(campaign.getTrafficSourceId())
                .map(TrafficSource::getCode)
                .orElse("");
        String offerName = offerLookup.findOffer(workspaceId, campaign.getOfferId())
                .map(AffiliateOfferLookup.OfferSnapshot::name)
                .orElse("");
        List<String> tags = tagRepository
                .findAllByWorkspaceIdAndCampaignIdOrderByTagAsc(workspaceId, campaign.getId())
                .stream().map(tag -> tag.getTag()).toList();
        List<AdGroupView> adGroups = adGroupRepository
                .findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(workspaceId, campaign.getId())
                .stream().map(AdGroupView::from).toList();
        return CampaignView.from(campaign, trafficSourceCode, offerName, tags, adGroups);
    }

    static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new CampaignValidationException("page must be greater than or equal to 0.");
        }
        if (size < 1 || size > 100) {
            throw new CampaignValidationException("size must be between 1 and 100.");
        }
    }

    static CampaignStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return CampaignStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException("status filter is invalid.");
        }
    }

    static String normalizeCountry(String rawCountry) {
        if (rawCountry == null || rawCountry.isBlank()) {
            return null;
        }
        String normalized = rawCountry.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("^[A-Z]{2}$")) {
            throw new CampaignValidationException("country filter must be an ISO 3166-1 alpha-2 code.");
        }
        return normalized;
    }
}
