package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.campaign.api.CampaignMappingLookup;
import com.affiliateos.backend.campaign.api.CampaignMappingLookup.MappingSnapshot;
import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup;
import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup.AccountSnapshot;
import com.affiliateos.backend.tracking.domain.CompletenessState;
import com.affiliateos.backend.tracking.domain.DataQualityEvent;
import com.affiliateos.backend.tracking.domain.DataSyncState;
import com.affiliateos.backend.tracking.domain.GoogleAdsDailyMetric;
import com.affiliateos.backend.tracking.domain.GoogleAdsMetricBatch;
import com.affiliateos.backend.tracking.domain.MetricBatchKind;
import com.affiliateos.backend.tracking.domain.MetricBatchStatus;
import com.affiliateos.backend.tracking.domain.MetricDayState;
import com.affiliateos.backend.tracking.domain.MetricSource;
import com.affiliateos.backend.tracking.domain.QualityFlag;
import com.affiliateos.backend.tracking.domain.QualitySeverity;
import com.affiliateos.backend.tracking.domain.SyncStatus;
import com.affiliateos.backend.tracking.infrastructure.DataQualityEventRepository;
import com.affiliateos.backend.tracking.infrastructure.DataSyncStateRepository;
import com.affiliateos.backend.tracking.infrastructure.GoogleAdsDailyMetricRepository;
import com.affiliateos.backend.tracking.infrastructure.GoogleAdsMetricBatchRepository;
import com.affiliateos.backend.tracking.infrastructure.MetricDayStateRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Google Ads metrics push (4.6 §5.1 #4 / §7.2 / §15.5): Header token (4.4
 * traffic_source_accounts push token), batch idempotency, per-row validation
 * with partial acceptance, last-write-wins upsert, corrections, freshness
 * (data_sync_state) and per-day completeness (metric_day_state: PROVISIONAL
 * before cutoff; COMPLETE only after cutoff and 100% coverage; PARTIAL
 * otherwise; UNKNOWN when nothing is expected; one received row never makes a
 * day COMPLETE). Quality events are recorded per §15.5.
 */
@Service
public class GoogleAdsMetricsPushService {

    private static final String TRAFFIC_SOURCE = "GOOGLE_ADS";
    private static final Pattern EXTERNAL_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern CUSTOMER = Pattern.compile("^[0-9]{4,33}$");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000");

    private final TrafficSourceAccountLookup accountLookup;
    private final CampaignMappingLookup mappingLookup;
    private final GoogleAdsMetricBatchRepository batchRepository;
    private final GoogleAdsDailyMetricRepository metricRepository;
    private final DataSyncStateRepository syncStateRepository;
    private final MetricDayStateRepository dayStateRepository;
    private final DataQualityEventRepository qualityEventRepository;
    private final WorkspaceLookup workspaceLookup;
    private final MetricsProperties properties;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    public GoogleAdsMetricsPushService(
            TrafficSourceAccountLookup accountLookup,
            CampaignMappingLookup mappingLookup,
            GoogleAdsMetricBatchRepository batchRepository,
            GoogleAdsDailyMetricRepository metricRepository,
            DataSyncStateRepository syncStateRepository,
            MetricDayStateRepository dayStateRepository,
            DataQualityEventRepository qualityEventRepository,
            WorkspaceLookup workspaceLookup,
            MetricsProperties properties,
            Clock clock,
            JsonMapper jsonMapper
    ) {
        this.accountLookup = accountLookup;
        this.mappingLookup = mappingLookup;
        this.batchRepository = batchRepository;
        this.metricRepository = metricRepository;
        this.syncStateRepository = syncStateRepository;
        this.dayStateRepository = dayStateRepository;
        this.qualityEventRepository = qualityEventRepository;
        this.workspaceLookup = workspaceLookup;
        this.properties = properties;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    private record ValidRow(String campaignId, String adGroupId, LocalDate date, long impressions, long clicks,
                            BigDecimal cost) {
    }

    /**
     * Validation failures (400) must not roll back the REJECTED batch row /
     * quality events / sync failure recorded in the same transaction; that is
     * why they are declared as no-rollback exceptions.
     */
    @Transactional(noRollbackFor = {MetricsValidationException.class, TrackingValidationException.class})
    public MetricsPushResponse push(String rawToken, byte[] body) {
        Instant now = clock.instant();
        if (rawToken == null || rawToken.isBlank()) {
            throw new WebhookAuthenticationException();
        }
        String token = rawToken.trim();
        AccountSnapshot account = accountLookup.findByPushTokenHash(TrackingHashes.sha256Hex(token))
                .orElseThrow(WebhookAuthenticationException::new);
        if (!TRAFFIC_SOURCE.equals(account.trafficSource())) {
            throw new WebhookAuthenticationException();
        }
        if (!"ACTIVE".equals(account.status()) || !account.adsPushEnabled()) {
            throw new IntegrationForbiddenException();
        }
        if (body == null || body.length == 0) {
            throw new TrackingValidationException("Request body is required.");
        }
        if (body.length > MetricsProperties.MAX_BODY_BYTES) {
            throw new WebhookPayloadTooLargeException();
        }
        Map<String, Object> root;
        try {
            root = jsonMapper.readValue(body, new TypeReference<Map<String, Object>>() {
            });
        } catch (RuntimeException exception) {
            throw new TrackingValidationException("Malformed JSON body.");
        }
        UUID batchId = parseUuid(root.get("batchId"));
        if (batchId == null) {
            throw new TrackingValidationException("batchId is required (UUID).");
        }
        String customerId = normalizeCustomer(root.get("customerId"));
        if (customerId == null) {
            throw new TrackingValidationException("customerId is required (numeric customer id).");
        }
        String currency = normalizeCurrency(root.get("currency"));
        if (currency == null) {
            throw new TrackingValidationException("currency is required (ISO-4217).");
        }
        String timezone = trimToNull(root.get("timezone"));
        if (timezone == null) {
            throw new TrackingValidationException("timezone is required.");
        }
        Object rowsObject = root.get("rows");
        if (!(rowsObject instanceof List<?> rawRows)) {
            throw new TrackingValidationException("rows is required (array).");
        }
        UUID workspaceId = account.workspaceId();
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WebhookAuthenticationException::new);

        Optional<GoogleAdsMetricBatch> existingBatch = batchRepository
                .findByWorkspaceIdAndTrafficSourceAccountIdAndBatchId(workspaceId, account.accountId(), batchId);
        if (existingBatch.isPresent()) {
            GoogleAdsMetricBatch previous = existingBatch.get();
            recordQuality(workspaceId, account, null, "DUPLICATE_BATCH", QualitySeverity.INFO,
                    "batch re-pushed idempotently; previous result returned",
                    "DUPLICATE_BATCH:" + previous.getId(), now);
            return new MetricsPushResponse(batchId, previous.getAcceptedCount(), previous.getRejectedCount(),
                    previous.getAcceptedCount(), true, List.of());
        }
        if (!customerId.equals(account.externalAccountId())) {
            throw new TrackingValidationException("customerId must match the token account.");
        }
        if (rawRows.size() > properties.maxRows()) {
            recordQuality(workspaceId, account, null, "TOO_MANY_ROWS", QualitySeverity.WARN,
                    "batch exceeds the configured row limit", "TOO_MANY_ROWS:" + batchId, now);
            throw new MetricsValidationException("Batch exceeds the maximum row count.",
                    List.of(new MetricsPushResponse.RowError(null, "TOO_MANY_ROWS", "rows")));
        }
        if (!currency.equals(account.currency())) {
            recordQuality(workspaceId, account, null, "CURRENCY_MISMATCH", QualitySeverity.WARN,
                    "batch currency does not match the account currency", "CURRENCY_MISMATCH:" + batchId, now);
            throw new MetricsValidationException("currency must match the account currency.",
                    List.of(new MetricsPushResponse.RowError(null, "CURRENCY_MISMATCH", "currency")));
        }
        if (!timezone.equals(account.timezone())) {
            recordQuality(workspaceId, account, null, "TIMEZONE_MISMATCH", QualitySeverity.WARN,
                    "batch timezone does not match the account timezone", "TIMEZONE_MISMATCH:" + batchId, now);
            throw new MetricsValidationException("timezone must match the account timezone.",
                    List.of(new MetricsPushResponse.RowError(null, "TIMEZONE_MISMATCH", "timezone")));
        }
        ZoneId zone;
        try {
            zone = ZoneId.of(account.timezone());
        } catch (DateTimeException exception) {
            throw new TrackingValidationException("Account timezone is invalid.");
        }
        LocalDate todayLocal = LocalDate.now(clock.withZone(zone));

        List<ValidRow> validRows = new ArrayList<>();
        List<MetricsPushResponse.RowError> errors = new ArrayList<>();
        Set<String> seenCells = new HashSet<>();
        for (int index = 0; index < rawRows.size(); index++) {
            Object rowObject = rawRows.get(index);
            if (!(rowObject instanceof Map<?, ?> row)) {
                errors.add(new MetricsPushResponse.RowError(index, "ROW_MALFORMED", null));
                continue;
            }
            String campaignId = trimToNull(row.get("campaignId"));
            if (campaignId == null || !EXTERNAL_ID.matcher(campaignId).matches()) {
                errors.add(new MetricsPushResponse.RowError(index, "INVALID_CAMPAIGN_ID", "campaignId"));
                continue;
            }
            String adGroupRaw = trimToNull(row.get("adgroupId"));
            String adGroupId = adGroupRaw == null ? "" : adGroupRaw;
            if (!adGroupId.isEmpty() && !EXTERNAL_ID.matcher(adGroupId).matches()) {
                errors.add(new MetricsPushResponse.RowError(index, "INVALID_ADGROUP_ID", "adgroupId"));
                continue;
            }
            LocalDate date = parseDate(row.get("date"));
            if (date == null) {
                errors.add(new MetricsPushResponse.RowError(index, "DATE_INVALID", "date"));
                continue;
            }
            if (date.isAfter(todayLocal.plusDays(properties.maxFutureDays()))) {
                errors.add(new MetricsPushResponse.RowError(index, "FUTURE_DATE", "date"));
                continue;
            }
            Long impressions = nonNegativeCount(row.get("impressions"), "impressions", index, errors);
            if (impressions == null) {
                continue;
            }
            Long clicks = nonNegativeCount(row.get("clicks"), "clicks", index, errors);
            if (clicks == null) {
                continue;
            }
            BigDecimal cost = nonNegativeCost(row.get("cost"), "cost", index, errors);
            if (cost == null) {
                continue;
            }
            String cellKey = campaignId + "|" + adGroupId + "|" + date;
            if (!seenCells.add(cellKey)) {
                errors.add(new MetricsPushResponse.RowError(index, "DUPLICATE_ROW", "date"));
                continue;
            }
            validRows.add(new ValidRow(campaignId, adGroupId, date, impressions, clicks, cost));
        }

        int rowCount = rawRows.size();
        boolean anyAccepted = !validRows.isEmpty();
        TreeSet<LocalDate> dates = new TreeSet<>();
        for (ValidRow row : validRows) {
            dates.add(row.date());
        }
        LocalDate from = dates.isEmpty() ? null : dates.first();
        LocalDate to = dates.isEmpty() ? null : dates.last();
        String errorSummary = errors.isEmpty() ? null
                : (anyAccepted ? errors.size() + " row(s) rejected" : "All rows were rejected");
        GoogleAdsMetricBatch batch = batchRepository.saveAndFlush(GoogleAdsMetricBatch.create(
                workspaceId, account.accountId(), batchId, rowCount, validRows.size(), errors.size(), rowCount,
                anyAccepted ? MetricBatchStatus.PROCESSED : MetricBatchStatus.REJECTED, MetricBatchKind.PUSH,
                from, to, errorSummary, TrackingHashes.sha256Hex(body), now));

        if (!anyAccepted) {
            recordFailure(workspaceId, account, now);
            recordRowErrors(workspaceId, account, errors, batch.getId(), now);
            throw new MetricsValidationException("All rows were rejected.", errors);
        }
        recordSuccess(workspaceId, account, batch.getId(), to, now);
        for (ValidRow row : validRows) {
            upsertMetric(workspaceId, account, batch.getId(), customerId, currency, row, now);
        }
        for (LocalDate date : dates) {
            recomputeDayState(workspaceId, account, customerId, date, batch.getId(), zone, now);
        }
        if (!errors.isEmpty()) {
            recordRowErrors(workspaceId, account, errors, batch.getId(), now);
        }
        return new MetricsPushResponse(batchId, validRows.size(), errors.size(), validRows.size(), false, errors);
    }

    private void upsertMetric(
            UUID workspaceId,
            AccountSnapshot account,
            UUID batchRowId,
            String customerId,
            String currency,
            ValidRow row,
            Instant now
    ) {
        Optional<GoogleAdsDailyMetric> existing = metricRepository
                .findByWorkspaceIdAndGoogleAdsCustomerIdAndGoogleAdsCampaignIdAndGoogleAdsAdgroupIdAndReportDate(
                        workspaceId, customerId, row.campaignId(), row.adGroupId(), row.date());
        if (existing.isPresent()) {
            GoogleAdsDailyMetric metric = existing.get();
            boolean changed = metric.getImpressions() != row.impressions()
                    || metric.getClicks() != row.clicks()
                    || metric.getCost().compareTo(row.cost()) != 0
                    || !metric.getCurrency().equals(currency);
            metric.applyValues(row.impressions(), row.clicks(), row.cost(), currency,
                    MetricSource.ADS_FRONT_PUSH, batchRowId, now);
            metricRepository.saveAndFlush(metric);
            if (changed) {
                recordQuality(workspaceId, account, row.date(), "CORRECTION_RECEIVED", QualitySeverity.INFO,
                        "existing metric cell corrected by a later batch",
                        "CORRECTION_RECEIVED:" + row.campaignId() + "|" + row.adGroupId() + "|" + row.date()
                                + ":" + batchRowId, now);
            }
            return;
        }
        metricRepository.saveAndFlush(GoogleAdsDailyMetric.create(
                workspaceId, account.accountId(), customerId, row.campaignId(), row.adGroupId(), row.date(),
                row.impressions(), row.clicks(), row.cost(), currency, MetricSource.ADS_FRONT_PUSH,
                batchRowId, now));
    }

    /**
     * Expected cells = ACTIVE mapping cells (campaign/adgroup) UNION previously
     * received cells for the day; received = rows present after this batch;
     * missing = expected - received. State is decided by cutoff + coverage:
     * before cutoff PROVISIONAL; after cutoff COMPLETE only on 100% coverage,
     * otherwise PARTIAL; nothing expected -> UNKNOWN.
     */
    private void recomputeDayState(
            UUID workspaceId,
            AccountSnapshot account,
            String customerId,
            LocalDate date,
            UUID batchRowId,
            ZoneId zone,
            Instant now
    ) {
        Set<String> expected = new LinkedHashSet<>();
        for (MappingSnapshot mapping : mappingLookup.findActiveMappingsForAccount(
                workspaceId, TRAFFIC_SOURCE, customerId)) {
            String adGroup = mapping.externalAdgroupId() == null ? "" : mapping.externalAdgroupId();
            expected.add(mapping.externalCampaignId() + "|" + adGroup);
        }
        List<GoogleAdsDailyMetric> rows = metricRepository
                .findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateAsc(workspaceId, date, date)
                .stream().filter(metric -> customerId.equals(metric.getGoogleAdsCustomerId())).toList();
        Set<String> received = new LinkedHashSet<>();
        for (GoogleAdsDailyMetric metric : rows) {
            String key = metric.getGoogleAdsCampaignId() + "|" + metric.getGoogleAdsAdgroupId();
            received.add(key);
            expected.add(key);
        }
        List<String> missing = expected.stream().filter(key -> !received.contains(key)).toList();
        List<Map<String, Object>> missingKeys = new ArrayList<>();
        for (String key : missing) {
            int separator = key.indexOf('|');
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("campaignId", key.substring(0, separator));
            entry.put("adGroupId", key.substring(separator + 1));
            missingKeys.add(entry);
        }
        Instant cutoff = date.plusDays(1).atTime(properties.cutoffHour(), 0).atZone(zone).toInstant();
        MetricDayState state = dayStateRepository
                .findForUpdateByAccountAndDate(workspaceId, account.accountId(), date)
                .orElseGet(() -> dayStateRepository.saveAndFlush(MetricDayState.create(
                        workspaceId, TRAFFIC_SOURCE, account.accountId(), date, cutoff, now)));
        state.recompute(expected.size(), rows.size(), missingKeys, cutoff, now);
        state.setQualityFlag(state.getState() == CompletenessState.PARTIAL ? QualityFlag.WARN : QualityFlag.OK);
        dayStateRepository.saveAndFlush(state);
        if (state.getState() == CompletenessState.PARTIAL) {
            recordQuality(workspaceId, account, date, "MISSING_METRICS_ROWS", QualitySeverity.WARN,
                    "expected metric rows are missing after the day cutoff",
                    "MISSING_METRICS_ROWS:" + account.accountId() + ":" + date, now);
            recordQuality(workspaceId, account, date, "PARTIAL_DAY", QualitySeverity.WARN,
                    "metric day is partial after the day cutoff",
                    "PARTIAL_DAY:" + account.accountId() + ":" + date, now);
        }
        if (!now.isBefore(cutoff)) {
            recordQuality(workspaceId, account, date, "LATE_PUSH", QualitySeverity.INFO,
                    "batch arrived after the day cutoff",
                    "LATE_PUSH:" + account.accountId() + ":" + date + ":" + batchRowId, now);
        }
    }

    private void recordSuccess(UUID workspaceId, AccountSnapshot account, UUID batchRowId, LocalDate maxDate,
                               Instant now) {
        DataSyncState state = syncState(workspaceId, account, now);
        SyncStatus previous = state.getStatus();
        state.recordSuccess(batchRowId, maxDate, now);
        state.changeStatus(SyncStatus.FRESH, now);
        syncStateRepository.saveAndFlush(state);
        if (previous == SyncStatus.STALE || previous == SyncStatus.DISCONNECTED) {
            recordQuality(workspaceId, account, null, "RECOVERY_BACKFILL", QualitySeverity.INFO,
                    "account recovered from a stale/disconnected feed",
                    "RECOVERY_BACKFILL:" + account.accountId() + ":" + batchRowId, now);
        }
    }

    private void recordFailure(UUID workspaceId, AccountSnapshot account, Instant now) {
        DataSyncState state = syncState(workspaceId, account, now);
        state.recordFailure("VALIDATION_FAILED", now);
        syncStateRepository.saveAndFlush(state);
    }

    private DataSyncState syncState(UUID workspaceId, AccountSnapshot account, Instant now) {
        return syncStateRepository.findByWorkspaceIdAndTrafficSourceAccountId(workspaceId, account.accountId())
                .orElseGet(() -> syncStateRepository.saveAndFlush(DataSyncState.create(
                        workspaceId, TRAFFIC_SOURCE, account.accountId(), null, null, now)));
    }

    private void recordRowErrors(
            UUID workspaceId,
            AccountSnapshot account,
            List<MetricsPushResponse.RowError> errors,
            UUID batchRowId,
            Instant now
    ) {
        Set<String> codes = new TreeSet<>();
        for (MetricsPushResponse.RowError error : errors) {
            codes.add(error.code());
        }
        for (String code : codes) {
            QualitySeverity severity = "DUPLICATE_ROW".equals(code) ? QualitySeverity.INFO : QualitySeverity.WARN;
            recordQuality(workspaceId, account, null, code, severity,
                    "metrics row rejected (" + code + ")", code + ":" + batchRowId, now);
        }
    }

    private void recordQuality(
            UUID workspaceId,
            AccountSnapshot account,
            LocalDate reportDate,
            String code,
            QualitySeverity severity,
            String message,
            String dedupeKey,
            Instant now
    ) {
        if (dedupeKey != null && qualityEventRepository.existsByWorkspaceIdAndDedupeKey(workspaceId, dedupeKey)) {
            return;
        }
        qualityEventRepository.save(DataQualityEvent.create(
                workspaceId, TRAFFIC_SOURCE, account.accountId(), reportDate, "TRAFFIC_SOURCE_ACCOUNT",
                account.accountId(), code, severity, message, null, dedupeKey, now));
    }

    private static Long nonNegativeCount(Object raw, String field, int rowIndex,
                                         List<MetricsPushResponse.RowError> errors) {
        if (raw == null || (raw instanceof String text && text.isBlank())) {
            return 0L;
        }
        BigDecimal value;
        try {
            value = raw instanceof Number number ? new BigDecimal(number.toString())
                    : new BigDecimal(String.valueOf(raw).trim());
        } catch (RuntimeException exception) {
            errors.add(new MetricsPushResponse.RowError(rowIndex, "INVALID_NUMBER", field));
            return null;
        }
        if (value.signum() < 0) {
            errors.add(new MetricsPushResponse.RowError(rowIndex, "NEGATIVE_VALUE", field));
            return null;
        }
        try {
            return value.stripTrailingZeros().scale() > 0 ? invalidNumber(field, rowIndex, errors)
                    : value.longValueExact();
        } catch (ArithmeticException exception) {
            return invalidNumber(field, rowIndex, errors);
        }
    }

    private static Long invalidNumber(String field, int rowIndex, List<MetricsPushResponse.RowError> errors) {
        errors.add(new MetricsPushResponse.RowError(rowIndex, "INVALID_NUMBER", field));
        return null;
    }

    private static BigDecimal nonNegativeCost(Object raw, String field, int rowIndex,
                                              List<MetricsPushResponse.RowError> errors) {
        if (raw == null || (raw instanceof String text && text.isBlank())) {
            return BigDecimal.ZERO;
        }
        BigDecimal value;
        try {
            value = raw instanceof Number number ? new BigDecimal(number.toString())
                    : new BigDecimal(String.valueOf(raw).trim());
        } catch (RuntimeException exception) {
            errors.add(new MetricsPushResponse.RowError(rowIndex, "INVALID_NUMBER", field));
            return null;
        }
        if (value.signum() < 0) {
            errors.add(new MetricsPushResponse.RowError(rowIndex, "NEGATIVE_VALUE", field));
            return null;
        }
        if (value.scale() > 6 || value.compareTo(MAX_AMOUNT) >= 0) {
            errors.add(new MetricsPushResponse.RowError(rowIndex, "INVALID_NUMBER", field));
            return null;
        }
        return value.setScale(6, RoundingMode.UNNECESSARY);
    }

    private static LocalDate parseDate(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return LocalDate.parse(String.valueOf(raw).trim());
        } catch (DateTimeException exception) {
            return null;
        }
    }

    private static UUID parseUuid(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(String.valueOf(raw).trim());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String normalizeCustomer(Object raw) {
        String value = trimToNull(raw);
        if (value == null) {
            return null;
        }
        String normalized = value.replace("-", "");
        return CUSTOMER.matcher(normalized).matches() ? normalized : null;
    }

    private static String normalizeCurrency(Object raw) {
        String value = trimToNull(raw);
        if (value == null) {
            return null;
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        return normalized.matches("^[A-Z]{3}$") ? normalized : null;
    }

    private static String trimToNull(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }
}
