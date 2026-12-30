package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.tracking.application.ConversionViews.RematchResult;
import com.affiliateos.backend.tracking.domain.AttributionMethod;
import com.affiliateos.backend.tracking.domain.AttributionRecord;
import com.affiliateos.backend.tracking.domain.AttributionStatus;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.infrastructure.AttributionRecordRepository;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Versioned rematch (4.6 §15.4): inside the workspace lock, re-resolve the
 * attribution of conversions; a changed result inserts a NEW attribution
 * version (old row is_current=false, never rewritten) and syncs the conversions
 * redundancy. Identical results are a no-op (idempotent). Default selector
 * (all=true / date range on received_at) only processes conversions whose
 * current attribution is UNMATCHED / PARTIAL / AMBIGUOUS (or missing); explicit
 * conversionIds may also rematch ATTRIBUTED conversions. Audit
 * TRACKING_CONVERSIONS_REMATCHED {tried, matched, unmatched, ambiguous, changed}.
 */
@Service
public class RematchService {

    private static final int MAX_IDS = 200;
    private static final int MAX_SCAN = 1000;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final ConversionRepository conversionRepository;
    private final AttributionRecordRepository attributionRepository;
    private final AttributionResolver resolver;
    private final Clock clock;

    public RematchService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            ConversionRepository conversionRepository,
            AttributionRecordRepository attributionRepository,
            AttributionResolver resolver,
            Clock clock
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.conversionRepository = conversionRepository;
        this.attributionRepository = attributionRepository;
        this.resolver = resolver;
        this.clock = clock;
    }

    @Transactional
    public RematchResult rematch(
            UUID workspaceId,
            UUID actorUserId,
            List<UUID> conversionIds,
            Boolean all,
            LocalDate dateFrom,
            LocalDate dateTo
    ) {
        Instant now = clock.instant();
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, TrackingPermissions.MANAGE);

        Selection selection = selectCandidates(workspaceId, conversionIds, all, dateFrom, dateTo);
        List<UUID> candidateIds = selection.ids();
        boolean truncated = selection.truncated();
        int tried = 0;
        int matched = 0;
        int unmatched = 0;
        int ambiguous = 0;
        int changed = 0;
        for (UUID conversionId : candidateIds) {
            Conversion conversion = conversionRepository.findByIdAndWorkspaceIdForUpdate(conversionId, workspaceId)
                    .orElseThrow(ConversionNotFoundException::new);
            Optional<AttributionRecord> current = attributionRepository
                    .findByWorkspaceIdAndConversionIdAndCurrentTrue(workspaceId, conversionId);
            AttributionResolver.Resolution resolution = resolver.resolve(
                    workspaceId, conversion.getSubidRaw(), conversion.getSubid2Raw());
            tried++;
            switch (resolution.attributionStatus()) {
                case ATTRIBUTED, PARTIAL -> matched++;
                case AMBIGUOUS -> ambiguous++;
                default -> unmatched++;
            }
            LocalDate campaignLocalDate = null;
            if (resolution.attributed() && resolution.accountTimezone() != null) {
                Instant effective = conversion.getConversionTime() == null
                        ? conversion.getReceivedAt() : conversion.getConversionTime();
                try {
                    campaignLocalDate = effective.atZone(ZoneId.of(resolution.accountTimezone())).toLocalDate();
                } catch (DateTimeException exception) {
                    campaignLocalDate = null;
                }
            }
            boolean same = current.isPresent() && sameAsCurrent(current.get(), resolution)
                    && Objects.equals(conversion.getCampaignLocalDate(), campaignLocalDate);
            if (same) {
                continue;
            }
            List<AttributionRecord> existingVersions = attributionRepository
                    .findAllByWorkspaceIdAndConversionIdOrderByAttributionVersionDesc(workspaceId, conversionId);
            int nextVersion = existingVersions.isEmpty() ? 1 : existingVersions.get(0).getAttributionVersion() + 1;
            if (current.isPresent()) {
                AttributionRecord previous = current.get();
                previous.deactivate(now);
                attributionRepository.saveAndFlush(previous);
            }
            attributionRepository.saveAndFlush(AttributionRecord.create(
                    workspaceId, conversion.getId(), conversion.getNetworkAccountId(),
                    AttributionResolver.TRAFFIC_SOURCE_GOOGLE_ADS, resolution.externalAccountId(),
                    resolution.externalCampaignId(), resolution.externalAdgroupId(), "", resolution.externalClickId(),
                    resolution.campaignId(), resolution.adgroupId(), null, resolution.offerId(),
                    resolution.level(), resolution.attributionStatus(),
                    AttributionMethod.PLATFORM_LAST_CLICK_SUBID, "platform", AttributionResolver.MODEL_VERSION,
                    nextVersion, true, AttributionResolver.RULE_VERSION, conversion.getSubidRaw(),
                    conversion.getSubid2Raw(), null, "v1", resolution.attributed() ? now : null, now));
            conversion.applyAttribution(
                    AttributionResolver.TRAFFIC_SOURCE_GOOGLE_ADS, resolution.externalAccountId(),
                    resolution.externalCampaignId(), resolution.externalAdgroupId(), "", resolution.externalClickId(),
                    resolution.campaignId(), resolution.adgroupId(), resolution.offerId(),
                    resolution.matchStatus(), resolution.level(), nextVersion,
                    AttributionResolver.MODEL_VERSION, campaignLocalDate, now);
            conversionRepository.saveAndFlush(conversion);
            changed++;
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("tried", tried);
        metadata.put("matched", matched);
        metadata.put("unmatched", unmatched);
        metadata.put("ambiguous", ambiguous);
        metadata.put("changed", changed);
        metadata.put("truncated", truncated);
        auditLogService.recordSuccess(actorUserId, workspaceId, "TRACKING_CONVERSIONS_REMATCHED", "WORKSPACE",
                workspaceId.toString(), metadata);
        return new RematchResult(tried, matched, unmatched, ambiguous, changed, truncated);
    }

    private record Selection(List<UUID> ids, boolean truncated) {
    }

    private Selection selectCandidates(UUID workspaceId, List<UUID> conversionIds, Boolean all,
                                       LocalDate dateFrom, LocalDate dateTo) {
        boolean hasIds = conversionIds != null && !conversionIds.isEmpty();
        boolean selectAll = Boolean.TRUE.equals(all);
        boolean hasDates = dateFrom != null || dateTo != null;
        if (hasIds && (selectAll || hasDates)) {
            throw new TrackingValidationException("Specify either conversionIds, all=true, or a date range.");
        }
        if (selectAll && hasDates) {
            throw new TrackingValidationException("Specify either all=true or a date range, not both.");
        }
        if (!hasIds && !selectAll && !hasDates) {
            throw new TrackingValidationException("conversionIds, all=true or a date range is required.");
        }
        if (hasDates && (dateFrom == null || dateTo == null || dateFrom.isAfter(dateTo))) {
            throw new TrackingValidationException("dateFrom and dateTo are required and dateFrom must not be after dateTo.");
        }
        if (hasIds) {
            if (conversionIds.size() > MAX_IDS) {
                throw new TrackingValidationException("Too many conversionIds (max " + MAX_IDS + ").");
            }
            Set<UUID> unique = new LinkedHashSet<>(conversionIds);
            if (unique.contains(null)) {
                throw new TrackingValidationException("conversionIds must not contain null.");
            }
            List<UUID> ids = new ArrayList<>();
            for (UUID id : unique) {
                conversionRepository.findByIdAndWorkspaceId(id, workspaceId)
                        .orElseThrow(ConversionNotFoundException::new);
                ids.add(id);
            }
            return new Selection(ids, false);
        }
        // Fetch one extra row to detect that more candidates exist beyond the scan cap.
        List<Conversion> found = selectAll
                ? conversionRepository.findAllByWorkspaceIdOrderByReceivedAtAscIdAsc(
                        workspaceId, PageRequest.of(0, MAX_SCAN + 1))
                : conversionRepository.findAllByWorkspaceIdAndReceivedAtBetweenOrderByReceivedAtAscIdAsc(
                        workspaceId,
                        dateFrom.atStartOfDay(ZoneOffset.UTC).toInstant(),
                        dateTo.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
                        PageRequest.of(0, MAX_SCAN + 1));
        boolean truncated = found.size() > MAX_SCAN;
        List<Conversion> scanned = truncated ? found.subList(0, MAX_SCAN) : found;
        List<UUID> ids = new ArrayList<>();
        for (Conversion conversion : scanned) {
            Optional<AttributionRecord> current = attributionRepository
                    .findByWorkspaceIdAndConversionIdAndCurrentTrue(workspaceId, conversion.getId());
            if (current.isEmpty() || current.get().getAttributionStatus() != AttributionStatus.ATTRIBUTED) {
                ids.add(conversion.getId());
            }
        }
        return new Selection(ids, truncated);
    }

    private static boolean sameAsCurrent(AttributionRecord record, AttributionResolver.Resolution resolution) {
        return record.getAttributionStatus() == resolution.attributionStatus()
                && record.getAttributionLevel() == resolution.level()
                && Objects.equals(normalize(record.getExternalAccountId()), normalize(resolution.externalAccountId()))
                && Objects.equals(normalize(record.getExternalCampaignId()), normalize(resolution.externalCampaignId()))
                && Objects.equals(normalize(record.getExternalAdgroupId()), normalize(resolution.externalAdgroupId()))
                && Objects.equals(record.getExternalClickId(), resolution.externalClickId())
                && Objects.equals(record.getCampaignId(), resolution.campaignId())
                && Objects.equals(record.getAdgroupId(), resolution.adgroupId())
                && Objects.equals(record.getOfferId(), resolution.offerId())
                && AttributionResolver.RULE_VERSION.equals(record.getRuleVersion())
                && AttributionResolver.MODEL_VERSION.equals(record.getAttributionModelVersion());
    }

    private static String normalize(String value) {
        return value == null ? "" : value;
    }
}
