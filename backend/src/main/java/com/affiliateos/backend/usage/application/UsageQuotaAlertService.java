package com.affiliateos.backend.usage.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.notification.application.NotificationCommand;
import com.affiliateos.backend.notification.application.NotificationService;
import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.usage.infrastructure.UsageRecordRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Soft quota alerts (4.12.5 Phase 1): after a usage record is written, the
 * current UTC calendar-month total of that metric is compared with the
 * ops-configured quota. At 80% a USAGE_QUOTA_WARNING notification is created
 * for every active user holding {@code usage:read} (OWNER/ADMIN); at 100% a
 * critical USAGE_QUOTA_EXCEEDED notification. Dedup keys include
 * metric + period + threshold so each recipient gets at most one alert per
 * period/threshold. Usage is never blocked (complete plan limits are DEFERRED).
 */
@Service
public class UsageQuotaAlertService {

    private static final String TEMPLATE_WARNING = "USAGE_QUOTA_WARNING";
    private static final String TEMPLATE_EXCEEDED = "USAGE_QUOTA_EXCEEDED";
    private static final String USAGE_READ = "usage:read";

    private final UsageRecordRepository usageRecordRepository;
    private final NotificationService notificationService;
    private final WorkspaceAuthorizationService authorizationService;
    private final WorkspaceLookup workspaceLookup;
    private final UsageQuotaProperties quotaProperties;

    public UsageQuotaAlertService(
            UsageRecordRepository usageRecordRepository,
            NotificationService notificationService,
            WorkspaceAuthorizationService authorizationService,
            WorkspaceLookup workspaceLookup,
            UsageQuotaProperties quotaProperties
    ) {
        this.usageRecordRepository = usageRecordRepository;
        this.notificationService = notificationService;
        this.authorizationService = authorizationService;
        this.workspaceLookup = workspaceLookup;
        this.quotaProperties = quotaProperties;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void evaluateAfterRecord(
            UUID workspaceId,
            String metric,
            Instant occurredAt
    ) {
        BigDecimal limit = quotaProperties.getQuotas().get(metric);
        if (limit == null || limit.signum() <= 0) {
            return;
        }
        YearMonth period = YearMonth.from(occurredAt.atZone(ZoneOffset.UTC));
        Instant periodStart = period.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant periodEnd = period.plusMonths(1).atDay(1)
                .atStartOfDay(ZoneOffset.UTC).toInstant();
        BigDecimal observed = usageRecordRepository
                .sumQuantity(workspaceId, metric, periodStart, periodEnd);
        if (observed == null) {
            observed = BigDecimal.ZERO;
        }

        int threshold;
        String templateCode;
        if (observed.compareTo(limit) >= 0) {
            threshold = 100;
            templateCode = TEMPLATE_EXCEEDED;
        } else if (observed.multiply(BigDecimal.valueOf(100))
                .compareTo(limit.multiply(BigDecimal.valueOf(80))) >= 0) {
            threshold = 80;
            templateCode = TEMPLATE_WARNING;
        } else {
            return;
        }

        String workspaceName = workspaceLookup.findById(workspaceId)
                .map(WorkspaceLookup.WorkspaceSnapshot::name)
                .orElse("Workspace");
        List<UUID> recipients = authorizationService
                .findActiveUserIdsWithPermission(workspaceId, USAGE_READ);
        if (recipients.isEmpty()) {
            return;
        }

        String periodText = period.toString();
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("workspaceName", workspaceName);
        variables.put("observed", observed.stripTrailingZeros().toPlainString());
        variables.put("limit", limit.stripTrailingZeros().toPlainString());
        variables.put("metric", metric);
        variables.put("period", periodText);
        if (threshold == 80) {
            variables.put("threshold", "80");
        }
        String dedupKey = (threshold == 100 ? "USAGE_QUOTA_EXCEEDED:" : "USAGE_QUOTA_WARNING:")
                + metric + ":" + periodText + ":" + threshold;

        for (UUID recipient : recipients) {
            notificationService.create(new NotificationCommand(
                    workspaceId,
                    recipient,
                    NotificationCategory.USAGE,
                    templateCode,
                    templateCode,
                    null,
                    variables,
                    dedupKey
            ));
        }
    }
}
