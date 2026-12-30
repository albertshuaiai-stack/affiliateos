package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.affiliate.api.AffiliateOfferLookup;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.campaign.domain.AdGroup;
import com.affiliateos.backend.campaign.domain.AdGroupStatus;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignOffer;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.domain.CampaignTag;
import com.affiliateos.backend.campaign.domain.TargetType;
import com.affiliateos.backend.campaign.domain.TrafficSource;
import com.affiliateos.backend.campaign.infrastructure.AdGroupRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignOfferRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignTagRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class CampaignManagementService {

    private static final String RESOURCE_TYPE = "CAMPAIGN";

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final CampaignRepository campaignRepository;
    private final CampaignOfferRepository campaignOfferRepository;
    private final AdGroupRepository adGroupRepository;
    private final CampaignTagRepository tagRepository;
    private final TrafficSourceRepository trafficSourceRepository;
    private final AffiliateOfferLookup offerLookup;
    private final CampaignQueryService queryService;

    public CampaignManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            CampaignRepository campaignRepository,
            CampaignOfferRepository campaignOfferRepository,
            AdGroupRepository adGroupRepository,
            CampaignTagRepository tagRepository,
            TrafficSourceRepository trafficSourceRepository,
            AffiliateOfferLookup offerLookup,
            CampaignQueryService queryService
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.campaignRepository = campaignRepository;
        this.campaignOfferRepository = campaignOfferRepository;
        this.adGroupRepository = adGroupRepository;
        this.tagRepository = tagRepository;
        this.trafficSourceRepository = trafficSourceRepository;
        this.offerLookup = offerLookup;
        this.queryService = queryService;
    }

    @Transactional
    public CampaignView createCampaign(
            UUID workspaceId,
            UUID actorUserId,
            UUID offerId,
            String name,
            String code,
            String description,
            String country,
            String language,
            BigDecimal dailyBudget,
            String budgetCurrency,
            String targetType,
            BigDecimal targetValue,
            String startDate,
            String endDate,
            List<String> tags,
            String adGroupName,
            String trafficSourceCode
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);

        AffiliateOfferLookup.OfferSnapshot offer = offerLookup.findOffer(workspaceId, offerId)
                .orElseThrow(CampaignOfferNotFoundException::new);
        if ("ARCHIVED".equals(offer.status())) {
            throw new CampaignValidationException("offer is archived and cannot be used for a new campaign.");
        }
        String normalizedCountry = normalizeCountry(country);
        if (offer.countries() != null && !offer.countries().isEmpty()
                && !offer.countries().contains(normalizedCountry)) {
            throw new CampaignValidationException("country must be one of the offer's countries.");
        }
        String sourceCode = trafficSourceCode == null || trafficSourceCode.isBlank()
                ? "GOOGLE_ADS"
                : trafficSourceCode.trim().toUpperCase(Locale.ROOT);
        TrafficSource trafficSource = trafficSourceRepository.findByCode(sourceCode)
                .orElseThrow(TrafficSourceNotFoundException::new);
        if (trafficSource.getStatus() != com.affiliateos.backend.campaign.domain.TrafficSourceStatus.ACTIVE) {
            throw new CampaignValidationException("traffic source is archived.");
        }
        String resolvedCode = resolveCode(workspaceId, name, code);

        Campaign campaign;
        try {
            campaign = Campaign.create(
                    workspaceId,
                    trafficSource.getId(),
                    offerId,
                    name,
                    resolvedCode,
                    description,
                    normalizedCountry,
                    language,
                    dailyBudget,
                    budgetCurrency,
                    parseTargetType(targetType),
                    targetValue,
                    parseDate(startDate, "startDate"),
                    parseDate(endDate, "endDate"),
                    null,
                    null,
                    actorUserId
            );
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        campaignRepository.saveAndFlush(campaign);

        campaignOfferRepository.saveAndFlush(
                CampaignOffer.createPrimary(workspaceId, campaign.getId(), offerId, normalizedCountry));

        String groupName = adGroupName == null || adGroupName.isBlank() ? "Main" : adGroupName;
        try {
            adGroupRepository.saveAndFlush(AdGroup.create(workspaceId, campaign.getId(), groupName));
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }

        List<String> normalizedTags = normalizeTags(tags);
        saveTags(workspaceId, campaign.getId(), normalizedTags);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("offerId", offerId.toString());
        metadata.put("code", campaign.getCode());
        auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_CREATED", RESOURCE_TYPE,
                campaign.getId().toString(), metadata);
        if (!normalizedTags.isEmpty()) {
            auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_TAG_UPDATED", RESOURCE_TYPE,
                    campaign.getId().toString(), Map.of("tags", normalizedTags));
        }
        return queryService.toView(workspaceId, campaign);
    }

    @Transactional
    public CampaignView updateCampaign(
            UUID workspaceId,
            UUID actorUserId,
            UUID campaignId,
            String name,
            String description,
            BigDecimal dailyBudget,
            String budgetCurrency,
            String targetType,
            BigDecimal targetValue,
            String startDate,
            String endDate,
            List<String> tags
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        Campaign campaign = campaignRepository.findByIdAndWorkspaceIdForUpdate(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() == CampaignStatus.ARCHIVED || campaign.getStatus() == CampaignStatus.COMPLETED) {
            throw new InvalidCampaignStateException();
        }
        String beforeName = campaign.getName();
        String beforeDescription = campaign.getDescription();
        BigDecimal beforeBudget = campaign.getDailyBudget();
        String beforeCurrency = campaign.getBudgetCurrency();
        TargetType beforeTargetType = campaign.getTargetType();
        BigDecimal beforeTargetValue = campaign.getTargetValue();
        LocalDate beforeStart = campaign.getStartDate();
        LocalDate beforeEnd = campaign.getEndDate();

        try {
            campaign.updateDetails(
                    name,
                    description,
                    dailyBudget,
                    budgetCurrency,
                    parseTargetType(targetType),
                    targetValue,
                    parseDate(startDate, "startDate"),
                    parseDate(endDate, "endDate")
            );
        } catch (IllegalStateException exception) {
            throw new InvalidCampaignStateException();
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        List<String> changes = new ArrayList<>();
        if (!Objects.equals(campaign.getName(), beforeName)) {
            changes.add("name");
        }
        if (!Objects.equals(campaign.getDescription(), beforeDescription)) {
            changes.add("description");
        }
        if (!sameAmount(campaign.getDailyBudget(), beforeBudget)) {
            changes.add("daily_budget");
        }
        if (!Objects.equals(campaign.getBudgetCurrency(), beforeCurrency)) {
            changes.add("budget_currency");
        }
        if (campaign.getTargetType() != beforeTargetType) {
            changes.add("target_type");
        }
        if (!sameAmount(campaign.getTargetValue(), beforeTargetValue)) {
            changes.add("target_value");
        }
        if (!Objects.equals(campaign.getStartDate(), beforeStart)) {
            changes.add("start_date");
        }
        if (!Objects.equals(campaign.getEndDate(), beforeEnd)) {
            changes.add("end_date");
        }
        if (!changes.isEmpty()) {
            campaignRepository.saveAndFlush(campaign);
            auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_UPDATED", RESOURCE_TYPE,
                    campaignId.toString(), Map.of("changes", changes));
        }

        if (tags != null) {
            List<String> beforeTags = tagRepository
                    .findAllByWorkspaceIdAndCampaignIdOrderByTagAsc(workspaceId, campaignId)
                    .stream().map(CampaignTag::getTag).toList();
            List<String> normalizedTags = normalizeTags(tags);
            if (!new LinkedHashSet<>(beforeTags).equals(new LinkedHashSet<>(normalizedTags))) {
                tagRepository.deleteAllByWorkspaceIdAndCampaignId(workspaceId, campaignId);
                tagRepository.flush();
                saveTags(workspaceId, campaignId, normalizedTags);
                auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_TAG_UPDATED", RESOURCE_TYPE,
                        campaignId.toString(), Map.of("tags", normalizedTags));
            }
        }
        return queryService.toView(workspaceId, campaign);
    }

    @Transactional
    public CampaignView changeStatus(
            UUID workspaceId,
            UUID actorUserId,
            UUID campaignId,
            String operation
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        Campaign campaign = campaignRepository.findByIdAndWorkspaceIdForUpdate(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        CampaignStatus from = campaign.getStatus();
        CampaignStatus target = switch (operation) {
            case "pause" -> {
                if (from != CampaignStatus.ACTIVE) {
                    throw new InvalidCampaignStateException();
                }
                yield CampaignStatus.PAUSED;
            }
            case "resume" -> {
                if (from != CampaignStatus.PAUSED) {
                    throw new InvalidCampaignStateException();
                }
                yield CampaignStatus.ACTIVE;
            }
            case "complete" -> {
                if (from != CampaignStatus.ACTIVE && from != CampaignStatus.PAUSED) {
                    throw new InvalidCampaignStateException();
                }
                yield CampaignStatus.COMPLETED;
            }
            case "archive" -> {
                if (from == CampaignStatus.ARCHIVED) {
                    throw new InvalidCampaignStateException();
                }
                yield CampaignStatus.ARCHIVED;
            }
            default -> throw new CampaignValidationException("Unsupported campaign operation.");
        };
        try {
            campaign.changeStatus(target);
        } catch (IllegalStateException exception) {
            throw new InvalidCampaignStateException();
        }
        campaignRepository.saveAndFlush(campaign);
        auditLogService.recordSuccess(actorUserId, workspaceId, "CAMPAIGN_STATUS_CHANGED", RESOURCE_TYPE,
                campaignId.toString(), Map.of("from", from.name(), "to", target.name()));
        return queryService.toView(workspaceId, campaign);
    }

    @Transactional
    public AdGroupView createAdGroup(UUID workspaceId, UUID actorUserId, UUID campaignId, String name) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        Campaign campaign = campaignRepository.findByIdAndWorkspaceIdForUpdate(campaignId, workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() == CampaignStatus.ARCHIVED) {
            throw new InvalidCampaignStateException();
        }
        AdGroup adGroup;
        try {
            adGroup = AdGroup.create(workspaceId, campaignId, name);
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException(exception.getMessage());
        }
        if (adGroupRepository.existsByWorkspaceIdAndCampaignIdAndName(workspaceId, campaignId, adGroup.getName())) {
            throw new CampaignDataConflictException();
        }
        adGroupRepository.saveAndFlush(adGroup);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AD_GROUP_CREATED", "AD_GROUP",
                adGroup.getId().toString(), Map.of("campaignId", campaignId.toString()));
        return AdGroupView.from(adGroup);
    }

    @Transactional
    public AdGroupView updateAdGroup(
            UUID workspaceId,
            UUID actorUserId,
            UUID adGroupId,
            String name,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CampaignPermissions.MANAGE);
        AdGroup adGroup = adGroupRepository.findByIdAndWorkspaceIdForUpdate(adGroupId, workspaceId)
                .orElseThrow(AdGroupNotFoundException::new);
        if (adGroup.getStatus() == AdGroupStatus.ARCHIVED) {
            throw new InvalidAdGroupStateException();
        }
        Campaign campaign = campaignRepository.findByIdAndWorkspaceId(adGroup.getCampaignId(), workspaceId)
                .orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() == CampaignStatus.ARCHIVED) {
            throw new InvalidCampaignStateException();
        }
        List<String> changes = new ArrayList<>();
        if (name != null) {
            String before = adGroup.getName();
            try {
                adGroup.rename(name);
            } catch (IllegalArgumentException exception) {
                throw new CampaignValidationException(exception.getMessage());
            }
            if (!Objects.equals(before, adGroup.getName())) {
                if (adGroupRepository.existsByWorkspaceIdAndCampaignIdAndNameAndIdNot(
                        workspaceId, adGroup.getCampaignId(), adGroup.getName(), adGroupId)) {
                    throw new CampaignDataConflictException();
                }
                changes.add("name");
            }
        }
        if (status != null && !status.isBlank()) {
            AdGroupStatus next;
            try {
                next = AdGroupStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new CampaignValidationException("status is invalid.");
            }
            if (next != adGroup.getStatus()) {
                try {
                    adGroup.changeStatus(next);
                } catch (IllegalStateException exception) {
                    throw new InvalidAdGroupStateException();
                }
                changes.add("status");
            }
        }
        if (changes.isEmpty()) {
            return AdGroupView.from(adGroup);
        }
        adGroupRepository.saveAndFlush(adGroup);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AD_GROUP_UPDATED", "AD_GROUP",
                adGroupId.toString(), Map.of("campaignId", adGroup.getCampaignId().toString(), "changes", changes));
        return AdGroupView.from(adGroup);
    }

    private void saveTags(UUID workspaceId, UUID campaignId, List<String> tags) {
        for (String tag : tags) {
            tagRepository.save(CampaignTag.create(workspaceId, campaignId, tag));
        }
        if (!tags.isEmpty()) {
            tagRepository.flush();
        }
    }

    private static List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String tag : tags) {
            try {
                normalized.add(CampaignTag.normalize(tag));
            } catch (IllegalArgumentException exception) {
                throw new CampaignValidationException(exception.getMessage());
            }
        }
        if (normalized.size() > 20) {
            throw new CampaignValidationException("At most 20 tags are allowed.");
        }
        return List.copyOf(normalized);
    }

    private String resolveCode(UUID workspaceId, String name, String code) {
        if (code != null && !code.isBlank()) {
            if (campaignRepository.existsByWorkspaceIdAndCode(workspaceId, code.trim())) {
                throw new CampaignDataConflictException();
            }
            return code.trim();
        }
        String slug = name == null ? "" : name.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) {
            slug = "campaign";
        }
        if (slug.length() > 45) {
            slug = slug.substring(0, 45).replaceAll("-+$", "");
        }
        for (int attempt = 0; attempt < 8; attempt++) {
            String candidate = slug + "-" + UUID.randomUUID().toString().substring(0, 6);
            if (!campaignRepository.existsByWorkspaceIdAndCode(workspaceId, candidate)) {
                return candidate;
            }
        }
        throw new CampaignDataConflictException();
    }

    private static String normalizeCountry(String country) {
        if (country == null || country.isBlank()) {
            throw new CampaignValidationException("country is required.");
        }
        String normalized = country.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("^[A-Z]{2}$")) {
            throw new CampaignValidationException("country must be an ISO 3166-1 alpha-2 code.");
        }
        return normalized;
    }

    private static TargetType parseTargetType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return TargetType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new CampaignValidationException("targetType is invalid.");
        }
    }

    private static LocalDate parseDate(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException exception) {
            throw new CampaignValidationException(field + " must be a valid ISO date (yyyy-MM-dd).");
        }
    }

    private static boolean sameAmount(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            return left == right;
        }
        return left.compareTo(right) == 0;
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
