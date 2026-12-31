package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.AnomalyStatus;
import com.affiliateos.backend.analytics.domain.MetricAnomaly;
import com.affiliateos.backend.analytics.infrastructure.MetricAnomalyRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 4.10.5 anomaly read + state-transition API (design §5.1):
 * GET /anomalies (analytics:read; status/ruleCode/metricCode/dateFrom/dateTo
 * filters, page 0+/size 1..100, newest first; 400 VALIDATION_FAILED for bad
 * filters/dates); POST /anomalies/{id}/acknowledge|resolve|dismiss
 * (analytics:manage; lock Workspace -> requirePermissionForUpdate; 404
 * ANALYTICS_ANOMALY_NOT_FOUND for missing/cross-workspace ids; 409
 * INVALID_ANALYTICS_STATE for a transition the state machine forbids; note
 * optional, max 500 chars, stored on the anomaly and NOT copied into audit
 * metadata; the audit action is ANALYTICS_ANOMALY_ACKNOWLEDGED / _RESOLVED /
 * _DISMISSED with metadata ruleCode/metricCode/severity/status in the same
 * transaction).
 */
@Service
public class AnalyticsAnomalyQueryService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_RANGE_DAYS = 366;
    private static final int MAX_NOTE = 500;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final MetricAnomalyRepository anomalyRepository;
    private final AuditLogService auditLogService;

    public AnalyticsAnomalyQueryService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            MetricAnomalyRepository anomalyRepository,
            AuditLogService auditLogService
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.anomalyRepository = anomalyRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public Page<AnalyticsAnomalyView> listAnomalies(
            UUID actorUserId,
            UUID workspaceId,
            String rawStatus,
            String rawRuleCode,
            String rawMetricCode,
            LocalDate dateFrom,
            LocalDate dateTo,
            int page,
            int size
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidAnalyticsRequestException("page/size are out of range.");
        }
        AnomalyStatus status = parseStatus(rawStatus);
        String ruleCode = parseCode(rawRuleCode, "^[A-Z][A-Z0-9_]{1,39}$", true, "ruleCode");
        String metricCode = parseCode(rawMetricCode, "^[a-z][a-z0-9_]{1,39}$", false, "metricCode");
        if ((dateFrom == null) != (dateTo == null)) {
            throw new InvalidAnalyticsRequestException("dateFrom and dateTo must be provided together.");
        }
        if (dateFrom != null) {
            if (dateFrom.isAfter(dateTo)) {
                throw new InvalidAnalyticsRequestException("dateFrom must not be after dateTo.");
            }
            if (ChronoUnit.DAYS.between(dateFrom, dateTo) + 1 > MAX_RANGE_DAYS) {
                throw new InvalidAnalyticsRequestException("Date range must not exceed 366 days.");
            }
        }
        final AnomalyStatus statusFilter = status;
        final String ruleFilter = ruleCode;
        final String metricFilter = metricCode;
        final LocalDate fromFilter = dateFrom;
        final LocalDate toFilter = dateTo;
        Specification<MetricAnomaly> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("status"), statusFilter));
            }
            if (ruleFilter != null) {
                predicates.add(cb.equal(root.get("ruleCode"), ruleFilter));
            }
            if (metricFilter != null) {
                predicates.add(cb.equal(root.get("metricCode"), metricFilter));
            }
            if (fromFilter != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("metricDate"), fromFilter));
            }
            if (toFilter != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("metricDate"), toFilter));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "detectedAt").and(Sort.by(Sort.Direction.DESC, "id")));
        return anomalyRepository.findAll(specification, pageable).map(AnalyticsAnomalyView::from);
    }

    @Transactional
    public AnalyticsAnomalyView acknowledge(UUID actorUserId, UUID workspaceId, UUID anomalyId, String note) {
        return transition(actorUserId, workspaceId, anomalyId, note, AnomalyAction.ACKNOWLEDGE);
    }

    @Transactional
    public AnalyticsAnomalyView resolve(UUID actorUserId, UUID workspaceId, UUID anomalyId, String note) {
        return transition(actorUserId, workspaceId, anomalyId, note, AnomalyAction.RESOLVE);
    }

    @Transactional
    public AnalyticsAnomalyView dismiss(UUID actorUserId, UUID workspaceId, UUID anomalyId, String note) {
        return transition(actorUserId, workspaceId, anomalyId, note, AnomalyAction.DISMISS);
    }

    private enum AnomalyAction {
        ACKNOWLEDGE("ANALYTICS_ANOMALY_ACKNOWLEDGED"),
        RESOLVE("ANALYTICS_ANOMALY_RESOLVED"),
        DISMISS("ANALYTICS_ANOMALY_DISMISSED");

        private final String auditAction;

        AnomalyAction(String auditAction) {
            this.auditAction = auditAction;
        }
    }

    private AnalyticsAnomalyView transition(
            UUID actorUserId,
            UUID workspaceId,
            UUID anomalyId,
            String note,
            AnomalyAction action
    ) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(
                actorUserId, workspaceId, AnalyticsPermissions.MANAGE);
        if (note != null && note.length() > MAX_NOTE) {
            throw new InvalidAnalyticsRequestException("note must not exceed 500 characters.");
        }
        MetricAnomaly anomaly = anomalyRepository.findByIdAndWorkspaceId(anomalyId, workspaceId)
                .orElseThrow(AnalyticsAnomalyNotFoundException::new);
        Instant now = Instant.now();
        try {
            switch (action) {
                case ACKNOWLEDGE -> anomaly.acknowledge(actorUserId, note, now);
                case RESOLVE -> anomaly.resolve(actorUserId, note, now);
                case DISMISS -> anomaly.dismiss(actorUserId, note, now);
            }
        } catch (IllegalStateException exception) {
            throw new InvalidAnalyticsAnomalyStateException();
        }
        MetricAnomaly saved = anomalyRepository.saveAndFlush(anomaly);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("ruleCode", saved.getRuleCode());
        metadata.put("metricCode", saved.getMetricCode());
        metadata.put("severity", saved.getSeverity() == null ? null : saved.getSeverity().name());
        metadata.put("status", saved.getStatus() == null ? null : saved.getStatus().name());
        auditLogService.recordSuccess(
                actorUserId, workspaceId, action.auditAction,
                "ANALYTICS_ANOMALY", saved.getId().toString(), metadata);

        return AnalyticsAnomalyView.from(saved);
    }

    private static AnomalyStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return AnomalyStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidAnalyticsRequestException("status is invalid.");
        }
    }

    private static String parseCode(String raw, String pattern, boolean upper, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        value = upper ? value.toUpperCase(Locale.ROOT) : value.toLowerCase(Locale.ROOT);
        if (!value.matches(pattern)) {
            throw new InvalidAnalyticsRequestException(field + " is invalid.");
        }
        return value;
    }
}
