package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.tracking.application.ConversionViews.ConversionDetail;
import com.affiliateos.backend.tracking.application.ConversionViews.ConversionPage;
import com.affiliateos.backend.tracking.application.ConversionViews.ConversionView;
import com.affiliateos.backend.tracking.application.ConversionViews.StatusHistoryView;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.domain.MatchStatus;
import com.affiliateos.backend.tracking.infrastructure.AttributionRecordRepository;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.tracking.infrastructure.ConversionStatusHistoryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Management read APIs for conversions (4.6 §5.1 #5-7/#13): tracking:read (OWNER/ADMIN). */
@Service
public class TrackingQueryService {

    private final WorkspaceAuthorizationService authorizationService;
    private final ConversionRepository conversionRepository;
    private final AttributionRecordRepository attributionRepository;
    private final ConversionStatusHistoryRepository historyRepository;

    public TrackingQueryService(
            WorkspaceAuthorizationService authorizationService,
            ConversionRepository conversionRepository,
            AttributionRecordRepository attributionRepository,
            ConversionStatusHistoryRepository historyRepository
    ) {
        this.authorizationService = authorizationService;
        this.conversionRepository = conversionRepository;
        this.attributionRepository = attributionRepository;
        this.historyRepository = historyRepository;
    }

    @Transactional(readOnly = true)
    public ConversionPage listConversions(
            UUID workspaceId,
            UUID actorUserId,
            String rawStatus,
            String rawMatchStatus,
            UUID campaignId,
            UUID offerId,
            Boolean isTest,
            LocalDate dateFrom,
            LocalDate dateTo,
            int page,
            int size
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, TrackingPermissions.READ);
        if (page < 0) {
            throw new TrackingValidationException("page must be >= 0.");
        }
        if (size < 1 || size > 100) {
            throw new TrackingValidationException("size must be between 1 and 100.");
        }
        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw new TrackingValidationException("dateFrom must not be after dateTo.");
        }
        ConversionStatus status = parseStatus(rawStatus);
        MatchStatus matchStatus = parseMatchStatus(rawMatchStatus);
        // Phase A: workspace-scoped candidates are filtered/sorted/paginated in memory so optional
        // filters never rely on nullable query parameters (PostgreSQL cannot type a bare NULL bind).
        List<Conversion> filtered = conversionRepository
                .findAllByWorkspaceIdOrderByConversionTimeDescIdDesc(workspaceId).stream()
                .filter(conversion -> status == null || conversion.getStatus() == status)
                .filter(conversion -> matchStatus == null || conversion.getMatchStatus() == matchStatus)
                .filter(conversion -> campaignId == null || campaignId.equals(conversion.getCampaignId()))
                .filter(conversion -> offerId == null || offerId.equals(conversion.getOfferId()))
                .filter(conversion -> isTest == null || conversion.isTest() == isTest)
                .filter(conversion -> dateFrom == null || (conversion.getCampaignLocalDate() != null
                        && !conversion.getCampaignLocalDate().isBefore(dateFrom)))
                .filter(conversion -> dateTo == null || (conversion.getCampaignLocalDate() != null
                        && !conversion.getCampaignLocalDate().isAfter(dateTo)))
                .sorted(java.util.Comparator
                        .comparing(Conversion::getConversionTime,
                                java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()))
                        .thenComparing(conversion -> conversion.getId().toString(),
                                java.util.Comparator.reverseOrder()))
                .toList();
        long total = filtered.size();
        int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
        int fromIndex = Math.min(page * size, filtered.size());
        int toIndex = Math.min(fromIndex + size, filtered.size());
        List<ConversionView> content = filtered.subList(fromIndex, toIndex).stream()
                .map(ConversionView::from).toList();
        return new ConversionPage(content, page, size, total, totalPages);
    }

    @Transactional(readOnly = true)
    public ConversionDetail getConversion(UUID workspaceId, UUID actorUserId, UUID conversionId) {
        authorizationService.requirePermission(actorUserId, workspaceId, TrackingPermissions.READ);
        Conversion conversion = conversionRepository.findByIdAndWorkspaceId(conversionId, workspaceId)
                .orElseThrow(ConversionNotFoundException::new);
        var current = attributionRepository
                .findByWorkspaceIdAndConversionIdAndCurrentTrue(workspaceId, conversionId)
                .map(ConversionViews.AttributionView::from).orElse(null);
        List<StatusHistoryView> history = historyRepository
                .findAllByWorkspaceIdAndConversionIdOrderByCreatedAtAsc(workspaceId, conversionId)
                .stream().map(StatusHistoryView::from).toList();
        return new ConversionDetail(ConversionView.from(conversion), current, history);
    }

    @Transactional(readOnly = true)
    public List<StatusHistoryView> listStatusHistory(UUID workspaceId, UUID actorUserId, UUID conversionId) {
        authorizationService.requirePermission(actorUserId, workspaceId, TrackingPermissions.READ);
        conversionRepository.findByIdAndWorkspaceId(conversionId, workspaceId)
                .orElseThrow(ConversionNotFoundException::new);
        return historyRepository
                .findAllByWorkspaceIdAndConversionIdOrderByCreatedAtAsc(workspaceId, conversionId)
                .stream().map(StatusHistoryView::from).toList();
    }

    private static ConversionStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ConversionStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new TrackingValidationException("status is invalid.");
        }
    }

    private static MatchStatus parseMatchStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MatchStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new TrackingValidationException("matchStatus is invalid.");
        }
    }
}
