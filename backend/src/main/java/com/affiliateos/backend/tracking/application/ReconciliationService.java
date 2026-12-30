package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.automation.api.OutboxEvent;
import com.affiliateos.backend.automation.api.OutboxEventService;
import com.affiliateos.backend.campaign.api.CampaignMappingLookup;
import com.affiliateos.backend.campaign.api.CampaignMappingLookup.MappingSnapshot;
import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup;
import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup.AccountSnapshot;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRecordView;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRunView;
import com.affiliateos.backend.tracking.domain.CompletenessState;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.domain.DataSyncState;
import com.affiliateos.backend.tracking.domain.FxRate;
import com.affiliateos.backend.tracking.domain.GoogleAdsDailyMetric;
import com.affiliateos.backend.tracking.domain.MetricDayState;
import com.affiliateos.backend.tracking.domain.ReconciliationDataState;
import com.affiliateos.backend.tracking.domain.ReconciliationRecord;
import com.affiliateos.backend.tracking.domain.ReconciliationRun;
import com.affiliateos.backend.tracking.domain.ReconciliationTrigger;
import com.affiliateos.backend.tracking.domain.SyncStatus;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.tracking.infrastructure.DataSyncStateRepository;
import com.affiliateos.backend.tracking.infrastructure.FxRateRepository;
import com.affiliateos.backend.tracking.infrastructure.GoogleAdsDailyMetricRepository;
import com.affiliateos.backend.tracking.infrastructure.MetricDayStateRepository;
import com.affiliateos.backend.tracking.infrastructure.ReconciliationRecordRepository;
import com.affiliateos.backend.tracking.infrastructure.ReconciliationRunRepository;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Reconciliation snapshot generation and query (4.6 §4 / §15.6, formula v2 :
 * ROAS/EPC/CPA/CVR facts as defined by 4.10 §7.4). Per (customer, external
 * campaign, external adgroup, report_date) cell: metrics facts (cost currency,
 * account timezone) + attributed non-test conversions by local date (platform
 * commission facts) + fx conversion via fx_rates (effective_from <= report_date,
 * fetched_at <= as_of, highest version) + completeness/freshness facts. Snapshots
 * are immutable as_of rows; queries default to the latest as_of per cell.
 */
@Service
public class ReconciliationService {

    private static final String TRAFFIC_SOURCE = "GOOGLE_ADS";
    private static final int SCALE = 6;

    private final WorkspaceAuthorizationService authorizationService;
    private final ReconciliationRunRepository runRepository;
    private final ReconciliationRecordRepository recordRepository;
    private final GoogleAdsDailyMetricRepository metricRepository;
    private final ConversionRepository conversionRepository;
    private final CampaignMappingLookup mappingLookup;
    private final TrafficSourceAccountLookup accountLookup;
    private final MetricDayStateRepository dayStateRepository;
    private final DataSyncStateRepository syncStateRepository;
    private final FxRateRepository fxRateRepository;
    private final OutboxEventService outboxEventService;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final int finalizationDays;

    public ReconciliationService(
            WorkspaceAuthorizationService authorizationService,
            ReconciliationRunRepository runRepository,
            ReconciliationRecordRepository recordRepository,
            GoogleAdsDailyMetricRepository metricRepository,
            ConversionRepository conversionRepository,
            CampaignMappingLookup mappingLookup,
            TrafficSourceAccountLookup accountLookup,
            MetricDayStateRepository dayStateRepository,
            DataSyncStateRepository syncStateRepository,
            FxRateRepository fxRateRepository,
            OutboxEventService outboxEventService,
            JsonMapper jsonMapper,
            Clock clock,
            @Value("${affiliateos.tracking.reconciliation.finalization-days:92}") int finalizationDays
    ) {
        this.authorizationService = authorizationService;
        this.runRepository = runRepository;
        this.recordRepository = recordRepository;
        this.metricRepository = metricRepository;
        this.conversionRepository = conversionRepository;
        this.mappingLookup = mappingLookup;
        this.accountLookup = accountLookup;
        this.dayStateRepository = dayStateRepository;
        this.syncStateRepository = syncStateRepository;
        this.fxRateRepository = fxRateRepository;
        this.outboxEventService = outboxEventService;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.finalizationDays = finalizationDays;
    }

    private record CellKey(String customer, String campaign, String adgroup, LocalDate date)
            implements Comparable<CellKey> {
        @Override
        public int compareTo(CellKey other) {
            int result = date.compareTo(other.date);
            if (result != 0) {
                return result;
            }
            result = customer.compareTo(other.customer);
            if (result != 0) {
                return result;
            }
            result = campaign.compareTo(other.campaign);
            return result != 0 ? result : adgroup.compareTo(other.adgroup);
        }
    }

    private static final class CellAggregate {
        private GoogleAdsDailyMetric metric;
        private final List<Conversion> conversions = new ArrayList<>();
    }

    @Transactional
    public ReconciliationRunView recompute(UUID workspaceId, LocalDate from, LocalDate to,
                                           ReconciliationTrigger trigger, Instant asOf) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new TrackingValidationException("windowFrom and windowTo are required and must be ordered.");
        }
        Instant now = clock.instant();
        Instant snapshotAsOf = asOf == null ? now : asOf;
        ReconciliationRun run = runRepository.saveAndFlush(ReconciliationRun.start(
                workspaceId, from, to, snapshotAsOf, trigger == null ? ReconciliationTrigger.MANUAL : trigger, now));

        Map<CellKey, CellAggregate> cells = new TreeMap<>();
        for (GoogleAdsDailyMetric metric : metricRepository
                .findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateAsc(workspaceId, from, to)) {
            CellKey key = new CellKey(metric.getGoogleAdsCustomerId(), metric.getGoogleAdsCampaignId(),
                    metric.getGoogleAdsAdgroupId(), metric.getReportDate());
            cells.computeIfAbsent(key, ignored -> new CellAggregate()).metric = metric;
        }
        for (Conversion conversion : conversionRepository
                .findAllByWorkspaceIdAndCampaignLocalDateBetweenAndTestFalseOrderByCampaignLocalDateAscIdAsc(
                        workspaceId, from, to)) {
            if (conversion.getExternalAccountId() == null || conversion.getExternalAccountId().isBlank()
                    || conversion.getExternalCampaignId() == null || conversion.getExternalCampaignId().isBlank()
                    || conversion.getCampaignLocalDate() == null) {
                continue;
            }
            String adgroup = conversion.getExternalAdgroupId() == null ? "" : conversion.getExternalAdgroupId();
            CellKey key = new CellKey(conversion.getExternalAccountId(), conversion.getExternalCampaignId(),
                    adgroup, conversion.getCampaignLocalDate());
            cells.computeIfAbsent(key, ignored -> new CellAggregate()).conversions.add(conversion);
        }
        int flagged = 0;
        for (Map.Entry<CellKey, CellAggregate> entry : cells.entrySet()) {
            ReconciliationRecord record = buildRecord(workspaceId, run.getId(), entry.getKey(), entry.getValue(),
                    snapshotAsOf, now);
            recordRepository.saveAndFlush(record);
            if (!record.getFlags().isEmpty()) {
                flagged++;
            }
        }
        run.complete(cells.size(), flagged, clock.instant());
        ReconciliationRun savedRun = runRepository.saveAndFlush(run);
        // X-01: reconciliation.completed is published in the same transaction (4.7/4.9/4.10 consume it).
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", savedRun.getId().toString());
        payload.put("workspaceId", workspaceId.toString());
        payload.put("windowFrom", from.toString());
        payload.put("windowTo", to.toString());
        payload.put("asOf", snapshotAsOf.toString());
        payload.put("cells", cells.size());
        payload.put("flagged", flagged);
        payload.put("status", savedRun.getStatus().name());
        payload.put("trigger", savedRun.getTrigger().name());
        outboxEventService.append(new OutboxEvent(
                "tracking.reconciliation.completed", workspaceId, "RECONCILIATION_RUN",
                savedRun.getId().toString(), jsonMapper.valueToTree(payload),
                "reconciliation.completed:" + savedRun.getId()));
        return ReconciliationRunView.from(savedRun);
    }

    private ReconciliationRecord buildRecord(UUID workspaceId, UUID runId, CellKey key, CellAggregate aggregate,
                                             Instant asOf, Instant now) {
        Set<String> flags = new LinkedHashSet<>();
        Optional<AccountSnapshot> accountOpt = accountLookup.findAccount(workspaceId, TRAFFIC_SOURCE, key.customer());
        UUID tsaId = accountOpt.map(AccountSnapshot::accountId).orElse(null);
        String accountCurrency = accountOpt.map(AccountSnapshot::currency).orElse(null);
        String accountTimezone = accountOpt.map(AccountSnapshot::timezone).orElse(null);

        boolean missingMapping = false;
        UUID internalCampaign = null;
        UUID internalAdgroup = null;
        UUID internalOffer = null;
        List<MappingSnapshot> rows = mappingLookup.findMappings(
                workspaceId, TRAFFIC_SOURCE, key.customer(), key.campaign(), key.adgroup());
        List<MappingSnapshot> levelRows = rows.stream()
                .filter(mapping -> mapping.externalAdId() == null || mapping.externalAdId().isEmpty()).toList();
        if (levelRows.size() == 1) {
            internalCampaign = levelRows.get(0).campaignId();
            internalAdgroup = key.adgroup().isEmpty() ? null : levelRows.get(0).adgroupId();
            internalOffer = levelRows.get(0).offerId();
        } else {
            if (!key.adgroup().isEmpty()) {
                List<MappingSnapshot> campaignRows = mappingLookup.findMappings(
                                workspaceId, TRAFFIC_SOURCE, key.customer(), key.campaign(), "").stream()
                        .filter(mapping -> mapping.externalAdgroupId() == null || mapping.externalAdgroupId().isEmpty())
                        .filter(mapping -> mapping.externalAdId() == null || mapping.externalAdId().isEmpty()).toList();
                if (campaignRows.size() == 1) {
                    internalCampaign = campaignRows.get(0).campaignId();
                    internalOffer = campaignRows.get(0).offerId();
                }
            }
            missingMapping = true;
        }

        GoogleAdsDailyMetric metric = aggregate.metric;
        Long clicks = metric == null ? null : metric.getClicks();
        Long impressions = metric == null ? null : metric.getImpressions();
        BigDecimal cost = metric == null ? null : metric.getCost();

        int pending = 0;
        int approved = 0;
        int rejected = 0;
        int reversed = 0;
        Set<String> commissionCurrencies = new LinkedHashSet<>();
        Map<ConversionStatus, BigDecimal> commissionSums = new LinkedHashMap<>();
        for (Conversion conversion : aggregate.conversions) {
            switch (conversion.getStatus()) {
                case PENDING -> pending++;
                case APPROVED -> approved++;
                case REJECTED -> rejected++;
                case REVERSED -> reversed++;
            }
            if (conversion.getCommissionAmount() != null) {
                String currency = conversion.getCommissionCurrency() == null ? "" : conversion.getCommissionCurrency();
                if (!currency.isEmpty()) {
                    commissionCurrencies.add(currency);
                }
                commissionSums.merge(conversion.getStatus(), conversion.getCommissionAmount(), BigDecimal::add);
            }
        }
        boolean multiCurrency = commissionCurrencies.size() > 1;
        String commissionCurrency = null;
        BigDecimal commissionPending = BigDecimal.ZERO;
        BigDecimal commissionApproved = BigDecimal.ZERO;
        BigDecimal commissionRejected = BigDecimal.ZERO;
        BigDecimal commissionReversed = BigDecimal.ZERO;
        if (multiCurrency) {
            flags.add("MULTI_CURRENCY");
        } else if (commissionCurrencies.size() == 1) {
            commissionCurrency = commissionCurrencies.iterator().next();
            commissionPending = commissionSums.getOrDefault(ConversionStatus.PENDING, BigDecimal.ZERO);
            commissionApproved = commissionSums.getOrDefault(ConversionStatus.APPROVED, BigDecimal.ZERO);
            commissionRejected = commissionSums.getOrDefault(ConversionStatus.REJECTED, BigDecimal.ZERO);
            commissionReversed = commissionSums.getOrDefault(ConversionStatus.REVERSED, BigDecimal.ZERO);
        }
        String costCurrency = metric != null ? metric.getCurrency()
                : (commissionCurrency != null ? commissionCurrency
                : (accountCurrency != null ? accountCurrency : "USD"));

        BigDecimal normalized = null;
        BigDecimal fxRate = null;
        String fxSource = null;
        LocalDate fxEffectiveDate = null;
        Integer fxVersion = null;
        if (!multiCurrency) {
            if (commissionApproved.signum() == 0) {
                normalized = BigDecimal.ZERO;
            } else if (commissionCurrency != null && commissionCurrency.equals(costCurrency)) {
                normalized = commissionApproved.setScale(SCALE, RoundingMode.HALF_UP);
            } else if (commissionCurrency != null) {
                Optional<FxRate> fx = fxRateRepository
                        .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                                commissionCurrency, costCurrency, key.date(), asOf);
                if (fx.isPresent()) {
                    fxRate = fx.get().getRate();
                    fxSource = fx.get().getSource().name();
                    fxEffectiveDate = fx.get().getEffectiveFrom();
                    fxVersion = fx.get().getVersion();
                    normalized = commissionApproved.multiply(fxRate).setScale(SCALE, RoundingMode.HALF_UP);
                } else {
                    flags.add("FX_MISSING");
                }
            }
        }
        if (metric == null && !aggregate.conversions.isEmpty()) {
            flags.add("MISSING_METRICS");
        }
        if (missingMapping) {
            flags.add("MISSING_MAPPING");
        }
        if (reversed > 0) {
            flags.add("STATUS_RESTATED");
        }

        CompletenessState completeness = null;
        boolean dayComplete = false;
        Instant freshnessAt = null;
        if (tsaId != null) {
            Optional<MetricDayState> dayState = dayStateRepository
                    .findByWorkspaceIdAndTrafficSourceAccountIdAndReportDate(workspaceId, tsaId, key.date());
            if (dayState.isPresent()) {
                completeness = dayState.get().getState();
                dayComplete = completeness == CompletenessState.COMPLETE;
                switch (completeness) {
                    case PROVISIONAL -> flags.add("BEFORE_CUTOFF");
                    case PARTIAL -> flags.add("PARTIAL_DAY");
                    default -> {
                    }
                }
            }
            Optional<DataSyncState> sync = syncStateRepository
                    .findByWorkspaceIdAndTrafficSourceAccountId(workspaceId, tsaId);
            if (sync.isPresent()) {
                freshnessAt = sync.get().getLastSuccessAt();
                if (sync.get().getStatus() == SyncStatus.STALE) {
                    flags.add("STALE_FEED");
                } else if (sync.get().getStatus() == SyncStatus.DISCONNECTED) {
                    flags.add("DISCONNECTED_ACCOUNT");
                }
            }
        }

        BigDecimal conversionRate = clicks != null && clicks > 0
                ? BigDecimal.valueOf(approved).divide(BigDecimal.valueOf(clicks), SCALE, RoundingMode.HALF_UP) : null;
        BigDecimal cpa = cost != null && cost.signum() > 0 && approved > 0
                ? cost.divide(BigDecimal.valueOf(approved), SCALE, RoundingMode.HALF_UP) : null;
        BigDecimal epc = normalized != null && clicks != null && clicks > 0
                ? normalized.divide(BigDecimal.valueOf(clicks), SCALE, RoundingMode.HALF_UP) : null;
        BigDecimal roas = normalized != null && cost != null && cost.signum() > 0
                ? normalized.divide(cost, SCALE, RoundingMode.HALF_UP) : null;

        ZoneId zone;
        try {
            zone = accountTimezone == null ? ZoneOffset.UTC : ZoneId.of(accountTimezone);
        } catch (RuntimeException exception) {
            zone = ZoneOffset.UTC;
        }
        LocalDate today = LocalDate.now(clock.withZone(zone));
        boolean finalizable = dayComplete
                && pending == 0
                && !flags.contains("MISSING_MAPPING")
                && !flags.contains("MISSING_METRICS")
                && !flags.contains("FX_MISSING")
                && !key.date().isAfter(today.minusDays(finalizationDays));
        ReconciliationDataState status = finalizable
                ? ReconciliationDataState.FINAL : ReconciliationDataState.PROVISIONAL;
        List<String> flagList = List.copyOf(flags);
        return ReconciliationRecord.create(
                workspaceId, runId, key.customer(), tsaId, key.campaign(), key.adgroup(),
                internalCampaign, internalAdgroup, internalOffer, key.date(), costCurrency,
                clicks, impressions, cost, pending, approved, rejected, reversed,
                commissionPending, commissionApproved, commissionRejected, commissionReversed,
                commissionCurrency, normalized, fxRate, fxSource, fxEffectiveDate, fxVersion,
                roas, epc, cpa, conversionRate, status, status, "v1", "v2", freshnessAt, completeness,
                flagList, flagList, asOf, now);
    }

    @Transactional(readOnly = true)
    public List<ReconciliationRecordView> query(
            UUID workspaceId,
            UUID actorUserId,
            UUID campaignId,
            UUID offerId,
            LocalDate dateFrom,
            LocalDate dateTo,
            Instant asOf,
            String rawGroupBy
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, TrackingPermissions.READ);
        if (dateFrom == null || dateTo == null || dateFrom.isAfter(dateTo)) {
            throw new TrackingValidationException("dateFrom and dateTo are required and dateFrom must not be after dateTo.");
        }
        String groupBy = rawGroupBy == null || rawGroupBy.isBlank() ? "cell" : rawGroupBy.trim().toLowerCase(Locale.ROOT);
        if (!Set.of("cell", "campaign", "adgroup", "offer").contains(groupBy)) {
            throw new TrackingValidationException("groupBy must be cell, campaign, adgroup or offer.");
        }
        List<ReconciliationRecord> rows = recordRepository
                .findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateDescAsOfDescIdAsc(workspaceId, dateFrom, dateTo);
        Map<String, ReconciliationRecord> latest = new LinkedHashMap<>();
        for (ReconciliationRecord row : rows) {
            if (campaignId != null && !campaignId.equals(row.getCampaignId())) {
                continue;
            }
            if (offerId != null && !offerId.equals(row.getOfferId())) {
                continue;
            }
            if (asOf != null && row.getAsOf().isAfter(asOf)) {
                continue;
            }
            String cellKey = row.getGoogleAdsCustomerId() + "|" + row.getGoogleAdsCampaignId() + "|"
                    + row.getGoogleAdsAdgroupId() + "|" + row.getReportDate();
            ReconciliationRecord previous = latest.get(cellKey);
            if (previous == null || row.getAsOf().isAfter(previous.getAsOf())) {
                latest.put(cellKey, row);
            }
        }
        List<ReconciliationRecord> chosen = new ArrayList<>(latest.values());
        chosen.sort(Comparator.comparing(ReconciliationRecord::getReportDate).reversed()
                .thenComparing(ReconciliationRecord::getAsOf, Comparator.reverseOrder())
                .thenComparing(ReconciliationRecord::getGoogleAdsCampaignId)
                .thenComparing(ReconciliationRecord::getGoogleAdsAdgroupId));
        if ("cell".equals(groupBy)) {
            return chosen.stream().map(ReconciliationRecordView::from).toList();
        }
        Map<String, List<ReconciliationRecord>> groups = new LinkedHashMap<>();
        for (ReconciliationRecord row : chosen) {
            String groupKey = switch (groupBy) {
                case "campaign" -> row.getCampaignId() != null
                        ? "c:" + row.getCampaignId()
                        : "ec:" + row.getGoogleAdsCustomerId() + "|" + row.getGoogleAdsCampaignId();
                case "offer" -> row.getOfferId() != null ? "o:" + row.getOfferId() : "none";
                case "adgroup" -> row.getAdgroupId() != null
                        ? "a:" + row.getAdgroupId()
                        : "cell:" + row.getGoogleAdsCustomerId() + "|" + row.getGoogleAdsCampaignId() + "|"
                                + row.getGoogleAdsAdgroupId();
                default -> "cell:" + row.getGoogleAdsCustomerId() + "|" + row.getGoogleAdsCampaignId() + "|"
                        + row.getGoogleAdsAdgroupId();
            };
            groups.computeIfAbsent(groupKey + "|" + row.getReportDate(), ignored -> new ArrayList<>()).add(row);
        }
        List<ReconciliationRecordView> result = new ArrayList<>();
        for (List<ReconciliationRecord> group : groups.values()) {
            result.add(aggregate(group, groupBy));
        }
        result.sort(Comparator.comparing(ReconciliationRecordView::reportDate).reversed()
                .thenComparing(view -> view.externalCampaignId() == null ? "" : view.externalCampaignId())
                .thenComparing(view -> view.externalAdGroupId() == null ? "" : view.externalAdGroupId()));
        return result;
    }

    private ReconciliationRecordView aggregate(List<ReconciliationRecord> rows, String groupBy) {
        ReconciliationRecord first = rows.get(0);
        Set<String> flags = new LinkedHashSet<>();
        Long clicks = null;
        Long impressions = null;
        BigDecimal cost = BigDecimal.ZERO;
        boolean hasMetric = false;
        boolean anyNullMetric = false;
        int pending = 0;
        int approved = 0;
        int rejected = 0;
        int reversed = 0;
        BigDecimal cPending = BigDecimal.ZERO;
        BigDecimal cApproved = BigDecimal.ZERO;
        BigDecimal cRejected = BigDecimal.ZERO;
        BigDecimal cReversed = BigDecimal.ZERO;
        Set<String> currencies = new LinkedHashSet<>();
        Set<String> costCurrencies = new LinkedHashSet<>();
        BigDecimal normalized = BigDecimal.ZERO;
        boolean normalizedComplete = true;
        boolean anyNormalized = false;
        Instant asOf = first.getAsOf();
        Instant freshness = first.getFreshnessAt();
        boolean allFinal = true;
        for (ReconciliationRecord row : rows) {
            flags.addAll(row.getFlags());
            if (row.getClicks() == null || row.getImpressions() == null || row.getCostAmount() == null) {
                anyNullMetric = true;
            } else {
                hasMetric = true;
                clicks = (clicks == null ? 0L : clicks) + row.getClicks();
                impressions = (impressions == null ? 0L : impressions) + row.getImpressions();
                cost = cost.add(row.getCostAmount());
                if (row.getCostCurrency() != null) {
                    costCurrencies.add(row.getCostCurrency());
                }
            }
            pending += row.getConversionsPending();
            approved += row.getConversionsApproved();
            rejected += row.getConversionsRejected();
            reversed += row.getConversionsReversed();
            cPending = cPending.add(row.getCommissionPending());
            cApproved = cApproved.add(row.getCommissionApproved());
            cRejected = cRejected.add(row.getCommissionRejected());
            cReversed = cReversed.add(row.getCommissionReversed());
            if (row.getCommissionCurrency() != null) {
                currencies.add(row.getCommissionCurrency());
            }
            if (row.getCommissionApprovedNormalized() == null) {
                normalizedComplete = false;
            } else {
                anyNormalized = true;
                normalized = normalized.add(row.getCommissionApprovedNormalized());
            }
            if (row.getAsOf().isAfter(asOf)) {
                asOf = row.getAsOf();
            }
            if (row.getFreshnessAt() != null && (freshness == null || row.getFreshnessAt().isAfter(freshness))) {
                freshness = row.getFreshnessAt();
            }
            if (row.getStatus() != ReconciliationDataState.FINAL) {
                allFinal = false;
            }
        }
        boolean metricComplete = hasMetric && !anyNullMetric;
        boolean costMultiCurrency = costCurrencies.size() > 1;
        if (costMultiCurrency) {
            // cost facts are never summed across currencies: drop cost and the cost-based ratios.
            flags.add("MULTI_CURRENCY");
        }
        Long clicksOut = metricComplete ? clicks : null;
        Long impressionsOut = metricComplete ? impressions : null;
        BigDecimal costOut = (metricComplete && !costMultiCurrency) ? cost : null;
        String costCurrencyOut = (metricComplete && !costMultiCurrency) ? first.getCostCurrency() : null;
        String commissionCurrency = currencies.size() == 1 ? currencies.iterator().next() : null;
        if (currencies.size() > 1) {
            flags.add("MULTI_CURRENCY");
            cPending = BigDecimal.ZERO;
            cApproved = BigDecimal.ZERO;
            cRejected = BigDecimal.ZERO;
            cReversed = BigDecimal.ZERO;
        }
        BigDecimal normalizedOut = (anyNormalized && normalizedComplete && currencies.size() <= 1) ? normalized : null;
        BigDecimal conversionRate = clicksOut != null && clicksOut > 0
                ? BigDecimal.valueOf(approved).divide(BigDecimal.valueOf(clicksOut), SCALE, RoundingMode.HALF_UP) : null;
        BigDecimal cpa = costOut != null && costOut.signum() > 0 && approved > 0
                ? costOut.divide(BigDecimal.valueOf(approved), SCALE, RoundingMode.HALF_UP) : null;
        BigDecimal epc = normalizedOut != null && clicksOut != null && clicksOut > 0
                ? normalizedOut.divide(BigDecimal.valueOf(clicksOut), SCALE, RoundingMode.HALF_UP) : null;
        BigDecimal roas = normalizedOut != null && costOut != null && costOut.signum() > 0
                ? normalizedOut.divide(costOut, SCALE, RoundingMode.HALF_UP) : null;
        String status = allFinal ? "FINAL" : "PROVISIONAL";
        List<String> flagList = List.copyOf(flags);
        return new ReconciliationRecordView(
                first.getReportDate(), null, null, null,
                "campaign".equals(groupBy) || "offer".equals(groupBy) ? first.getCampaignId() : null,
                "adgroup".equals(groupBy) ? first.getAdgroupId() : null,
                "offer".equals(groupBy) ? first.getOfferId() : null,
                costCurrencyOut,
                clicksOut, impressionsOut, costOut,
                pending, approved, rejected, reversed,
                cPending, cApproved, cRejected, cReversed, commissionCurrency, normalizedOut,
                null, null, null, null, roas, epc, cpa, conversionRate,
                status, status, first.getAttributionModelVersion(), first.getMetricFormulaVersion(),
                flagList, flagList, asOf, freshness,
                first.getCompleteness() == null ? null : first.getCompleteness().name(), groupBy);
    }
}
