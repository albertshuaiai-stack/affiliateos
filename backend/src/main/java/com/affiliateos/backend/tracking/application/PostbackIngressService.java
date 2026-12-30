package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.affiliate.api.AffiliateNetworkAccountLookup;
import com.affiliateos.backend.affiliate.api.AffiliateNetworkAccountLookup.NetworkAccountSnapshot;
import com.affiliateos.backend.automation.api.OutboxEvent;
import com.affiliateos.backend.automation.api.OutboxEventService;
import com.affiliateos.backend.platform.security.WebhookSignatureVerifier;
import com.affiliateos.backend.tracking.domain.AttributionMethod;
import com.affiliateos.backend.tracking.domain.AttributionRecord;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.domain.ConversionStatusHistory;
import com.affiliateos.backend.tracking.domain.DataQualityEvent;
import com.affiliateos.backend.tracking.domain.NetworkAccountWebhook;
import com.affiliateos.backend.tracking.domain.QualitySeverity;
import com.affiliateos.backend.tracking.domain.WebhookAuthResult;
import com.affiliateos.backend.tracking.domain.WebhookEvent;
import com.affiliateos.backend.tracking.domain.WebhookProcessingStatus;
import com.affiliateos.backend.tracking.domain.WebhookSourceType;
import com.affiliateos.backend.tracking.domain.WebhookTokenStatus;
import com.affiliateos.backend.tracking.infrastructure.AttributionRecordRepository;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.tracking.infrastructure.ConversionStatusHistoryRepository;
import com.affiliateos.backend.tracking.infrastructure.DataQualityEventRepository;
import com.affiliateos.backend.tracking.infrastructure.NetworkAccountWebhookRepository;
import com.affiliateos.backend.tracking.infrastructure.WebhookEventRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Affiliate postback ingress (4.6 §5.1 #1 / §7.1, R3-01 attribution, outbox
 * tracking.conversion.created / status_changed). Idempotency: webhook event
 * fingerprint + conversion (network_account_id, external_conversion_id).
 */
@Service
public class PostbackIngressService {

    public static final String ACCEPTED = "ACCEPTED";
    public static final String DUPLICATE = "DUPLICATE";
    public static final String UNMATCHED = "UNMATCHED";
    public static final String IGNORED = "IGNORED";

    public record IngestResult(String status) {
    }

    private final PostbackProperties properties;
    private final PostbackRateLimiter rateLimiter;
    private final NetworkAccountWebhookRepository webhookRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final AffiliateNetworkAccountLookup networkAccounts;
    private final PostbackAdapterRegistry adapterRegistry;
    private final ConversionRepository conversionRepository;
    private final ConversionStatusHistoryRepository historyRepository;
    private final AttributionRecordRepository attributionRepository;
    private final DataQualityEventRepository qualityEventRepository;
    private final WorkspaceLookup workspaceLookup;
    private final AttributionResolver resolver;
    private final OutboxEventService outboxEventService;
    private final PostbackAuthFailureRecorder authFailureRecorder;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    public PostbackIngressService(
            PostbackProperties properties,
            PostbackRateLimiter rateLimiter,
            NetworkAccountWebhookRepository webhookRepository,
            WebhookEventRepository webhookEventRepository,
            AffiliateNetworkAccountLookup networkAccounts,
            PostbackAdapterRegistry adapterRegistry,
            ConversionRepository conversionRepository,
            ConversionStatusHistoryRepository historyRepository,
            AttributionRecordRepository attributionRepository,
            DataQualityEventRepository qualityEventRepository,
            WorkspaceLookup workspaceLookup,
            AttributionResolver resolver,
            OutboxEventService outboxEventService,
            PostbackAuthFailureRecorder authFailureRecorder,
            Clock clock,
            JsonMapper jsonMapper
    ) {
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.webhookRepository = webhookRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.networkAccounts = networkAccounts;
        this.adapterRegistry = adapterRegistry;
        this.conversionRepository = conversionRepository;
        this.historyRepository = historyRepository;
        this.attributionRepository = attributionRepository;
        this.qualityEventRepository = qualityEventRepository;
        this.workspaceLookup = workspaceLookup;
        this.resolver = resolver;
        this.outboxEventService = outboxEventService;
        this.authFailureRecorder = authFailureRecorder;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public IngestResult ingest(
            String networkSlug,
            String rawToken,
            byte[] body,
            String rawQuery,
            String contentType,
            String remoteIp,
            String signatureHeader,
            String timestampHeader
    ) {
        Instant now = clock.instant();
        String limiterKey = remoteIp == null || remoteIp.isBlank() ? "unknown" : "ip:" + remoteIp;
        if (!rateLimiter.tryAcquire(limiterKey)) {
            throw new RateLimitExceededException();
        }
        int payloadLength = body != null && body.length > 0
                ? body.length
                : (rawQuery == null ? 0 : rawQuery.getBytes(StandardCharsets.UTF_8).length);
        if (payloadLength > PostbackProperties.MAX_BODY_BYTES) {
            throw new WebhookPayloadTooLargeException();
        }
        String token = rawToken == null ? "" : rawToken.trim();
        if (token.isEmpty()) {
            throw new WebhookAuthenticationException();
        }
        String tokenHash = TrackingHashes.sha256Hex(token);
        NetworkAccountWebhook webhook = webhookRepository.findByTokenHash(tokenHash)
                .filter(candidate -> candidate.getStatus() == WebhookTokenStatus.ACTIVE)
                .orElseThrow(WebhookAuthenticationException::new);
        UUID workspaceId = webhook.getWorkspaceId();
        UUID networkAccountId = webhook.getAccountId();
        NetworkAccountSnapshot account = networkAccounts.findById(workspaceId, networkAccountId)
                .filter(candidate -> "ACTIVE".equals(candidate.status()))
                .orElseThrow(WebhookAuthenticationException::new);
        if (account.networkCode() == null || networkSlug == null
                || !account.networkCode().trim().equalsIgnoreCase(networkSlug.trim())) {
            throw new WebhookAuthenticationException();
        }
        byte[] rawBytes = body != null && body.length > 0
                ? body
                : (rawQuery == null ? new byte[0] : rawQuery.getBytes(StandardCharsets.UTF_8));
        String fingerprint = TrackingHashes.sha256Hex(rawBytes);
        if (properties.hmacConfigured()) {
            WebhookSignatureVerifier.Result verification = WebhookSignatureVerifier.verify(
                    properties.hmacSecret(), timestampHeader, signatureHeader, rawBytes, now, properties.hmacWindow());
            if (!WebhookSignatureVerifier.isSuccess(verification)) {
                WebhookAuthResult authResult = verification == WebhookSignatureVerifier.Result.TIMESTAMP_OUT_OF_WINDOW
                        ? WebhookAuthResult.REPLAY : WebhookAuthResult.BAD_SIGNATURE;
                authFailureRecorder.record(workspaceId, networkAccountId, fingerprint, authResult,
                        contentType, remoteIp, now);
                throw new WebhookAuthenticationException();
            }
        }
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WebhookAuthenticationException::new);
        if (webhookEventRepository.existsByWorkspaceIdAndNetworkAccountIdAndSourceTypeAndEventFingerprint(
                workspaceId, networkAccountId, WebhookSourceType.AFFILIATE_POSTBACK, fingerprint)) {
            return new IngestResult(DUPLICATE);
        }

        Map<String, String> params = parseParams(body, rawQuery, contentType);
        Map<String, Object> rawPayload = new LinkedHashMap<>(params);
        WebhookEvent event = webhookEventRepository.saveAndFlush(WebhookEvent.create(
                workspaceId, networkAccountId, WebhookSourceType.AFFILIATE_POSTBACK, fingerprint,
                WebhookAuthResult.OK, WebhookProcessingStatus.RECEIVED, contentType, remoteIp, rawPayload, now));

        Optional<PostbackAdapter> adapterOpt = adapterRegistry.forNetworkCode(account.networkCode());
        if (adapterOpt.isEmpty()) {
            String source = account.networkCode() == null ? "UNKNOWN"
                    : account.networkCode().trim().toUpperCase(Locale.ROOT);
            recordQuality(workspaceId, source, networkAccountId, null, event.getId(), "UNKNOWN_TRAFFIC_SOURCE",
                    QualitySeverity.WARN, "no postback adapter registered for this network",
                    "UNKNOWN_TRAFFIC_SOURCE:" + fingerprint, now);
            event.markProcessed(WebhookProcessingStatus.IGNORED, "UNKNOWN_TRAFFIC_SOURCE", now);
            webhookEventRepository.saveAndFlush(event);
            return new IngestResult(IGNORED);
        }
        PostbackAdapter adapter = adapterOpt.get();
        ParsedPostback parsed = adapter.parse(params);
        if (parsed.status() == null) {
            recordQuality(workspaceId, adapter.trafficSource(), networkAccountId, null, event.getId(),
                    "UNKNOWN_CONVERSION_STATUS", QualitySeverity.WARN, "unknown platform conversion status",
                    "UNKNOWN_CONVERSION_STATUS:" + fingerprint, now);
            event.markProcessed(WebhookProcessingStatus.IGNORED, "UNKNOWN_CONVERSION_STATUS", now);
            webhookEventRepository.saveAndFlush(event);
            return new IngestResult(IGNORED);
        }

        Optional<Conversion> existing = conversionRepository.findForUpdateByAccountAndExternalId(
                workspaceId, networkAccountId, parsed.externalConversionId());
        if (existing.isPresent()) {
            return applyToExisting(workspaceId, networkAccountId, adapter, existing.get(), parsed, event, now);
        }
        return createConversion(workspaceId, networkAccountId, adapter, parsed, event, now);
    }

    private IngestResult applyToExisting(
            UUID workspaceId,
            UUID networkAccountId,
            PostbackAdapter adapter,
            Conversion conversion,
            ParsedPostback parsed,
            WebhookEvent event,
            Instant now
    ) {
        ConversionStatus current = conversion.getStatus();
        ConversionStatus next = parsed.status();
        if (current == next) {
            event.markProcessed(WebhookProcessingStatus.DUPLICATE, "DUPLICATE", now);
            webhookEventRepository.saveAndFlush(event);
            return new IngestResult(DUPLICATE);
        }
        if (!current.canTransitionTo(next)) {
            recordQuality(workspaceId, adapter.trafficSource(), networkAccountId, conversion.getId(), event.getId(),
                    "INVALID_STATUS_TRANSITION", QualitySeverity.WARN,
                    "illegal conversion status transition " + current + " -> " + next,
                    "INVALID_STATUS_TRANSITION:" + conversion.getId() + ":" + event.getId(), now);
            event.markProcessed(WebhookProcessingStatus.IGNORED, "INVALID_STATUS_TRANSITION", now);
            webhookEventRepository.saveAndFlush(event);
            return new IngestResult(IGNORED);
        }
        conversion.changeStatus(next, now);
        conversion.recordEvent(event.getId(), now);
        conversionRepository.saveAndFlush(conversion);
        historyRepository.save(ConversionStatusHistory.create(
                workspaceId, conversion.getId(), current, next, event.getId(), "platform status update",
                parsed.conversionTime(), now));
        event.markProcessed(WebhookProcessingStatus.PROCESSED, null, now);
        webhookEventRepository.saveAndFlush(event);
        appendOutbox(adapter, conversion, "tracking.conversion.status_changed", current, event, now);
        return new IngestResult(ACCEPTED);
    }

    private IngestResult createConversion(
            UUID workspaceId,
            UUID networkAccountId,
            PostbackAdapter adapter,
            ParsedPostback parsed,
            WebhookEvent event,
            Instant now
    ) {
        Conversion conversion = conversionRepository.saveAndFlush(Conversion.create(
                workspaceId, networkAccountId, parsed.externalConversionId(), null, parsed.status(),
                parsed.amount(), parsed.amountCurrency(), parsed.commissionAmount(), parsed.commissionCurrency(),
                parsed.conversionTime(), parsed.subid(), parsed.sub2id(), false, event.getId(), now));
        historyRepository.save(ConversionStatusHistory.create(
                workspaceId, conversion.getId(), null, parsed.status(), event.getId(), "postback received",
                parsed.conversionTime(), now));

        AttributionResolver.Resolution resolution = resolver.resolve(workspaceId, parsed.subid(), parsed.sub2id());
        boolean attributed = resolution.attributed();
        Instant effectiveTime = parsed.conversionTime() == null ? now : parsed.conversionTime();
        LocalDate campaignLocalDate = null;
        if (attributed && resolution.accountTimezone() != null) {
            try {
                campaignLocalDate = effectiveTime.atZone(ZoneId.of(resolution.accountTimezone())).toLocalDate();
            } catch (DateTimeException exception) {
                campaignLocalDate = null;
                recordQuality(workspaceId, adapter.trafficSource(), networkAccountId, conversion.getId(),
                        event.getId(), "TIMEZONE_INVALID", QualitySeverity.WARN,
                        "account timezone is not a valid zone; campaignLocalDate left null",
                        "TIMEZONE_INVALID:" + conversion.getId(), now);
            }
        }
        if (attributed && parsed.conversionTime() == null) {
            recordQuality(workspaceId, adapter.trafficSource(), networkAccountId, conversion.getId(), event.getId(),
                    "CONVERSION_TIME_FALLBACK", QualitySeverity.INFO,
                    "conversion_time missing; received_at is used for campaign_local_date",
                    "CONVERSION_TIME_FALLBACK:" + conversion.getId(), now);
        }
        conversion.applyAttribution(
                adapter.trafficSource(), resolution.externalAccountId(), resolution.externalCampaignId(),
                resolution.externalAdgroupId(), "", resolution.externalClickId(), resolution.campaignId(),
                resolution.adgroupId(), resolution.offerId(), resolution.matchStatus(), resolution.level(), 1,
                AttributionResolver.MODEL_VERSION, campaignLocalDate, now);
        conversionRepository.saveAndFlush(conversion);
        attributionRepository.save(AttributionRecord.create(
                workspaceId, conversion.getId(), networkAccountId, adapter.trafficSource(),
                resolution.externalAccountId(), resolution.externalCampaignId(), resolution.externalAdgroupId(),
                "", resolution.externalClickId(), resolution.campaignId(), resolution.adgroupId(), null,
                resolution.offerId(), resolution.level(), resolution.attributionStatus(),
                AttributionMethod.PLATFORM_LAST_CLICK_SUBID, "platform", AttributionResolver.MODEL_VERSION, 1,
                true, AttributionResolver.RULE_VERSION, parsed.subid(), parsed.sub2id(), parsed.adapterParams(),
                adapter.paramsSchemaVersion(), attributed ? now : null, now));
        for (AttributionResolver.QualityIssue issue : resolution.qualityIssues()) {
            recordQuality(workspaceId, adapter.trafficSource(), networkAccountId, conversion.getId(),
                    event.getId(), issue.code(), issue.severity(), issue.message(),
                    issue.code() + ":" + conversion.getId(), now);
        }
        event.markProcessed(attributed ? WebhookProcessingStatus.PROCESSED : WebhookProcessingStatus.UNMATCHED,
                attributed ? null : (resolution.matchStatus() == com.affiliateos.backend.tracking.domain.MatchStatus.AMBIGUOUS
                        ? "AMBIGUOUS" : "UNMATCHED"), now);
        webhookEventRepository.saveAndFlush(event);
        appendOutbox(adapter, conversion, "tracking.conversion.created", null, event, now);
        return new IngestResult(attributed ? ACCEPTED : UNMATCHED);
    }

    private void appendOutbox(
            PostbackAdapter adapter,
            Conversion conversion,
            String eventType,
            ConversionStatus previousStatus,
            WebhookEvent event,
            Instant now
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("conversionId", conversion.getId().toString());
        payload.put("workspaceId", conversion.getWorkspaceId().toString());
        payload.put("networkAccountId", conversion.getNetworkAccountId().toString());
        payload.put("networkCode", adapter.adapterCode().toUpperCase(Locale.ROOT));
        payload.put("status", conversion.getStatus().name());
        payload.put("previousStatus", previousStatus == null ? null : previousStatus.name());
        payload.put("conversionTime", conversion.getConversionTime() == null ? null : conversion.getConversionTime().toString());
        payload.put("campaignLocalDate", conversion.getCampaignLocalDate() == null ? null : conversion.getCampaignLocalDate().toString());
        payload.put("attributionVersion", conversion.getAttributionVersion());
        payload.put("attributionModelVersion", conversion.getAttributionModelVersion());
        payload.put("attributionLevel", conversion.getAttributionLevel().name());
        payload.put("matchStatus", conversion.getMatchStatus().name());
        payload.put("trafficSource", conversion.getTrafficSource());
        payload.put("externalAccountId", conversion.getExternalAccountId());
        payload.put("externalCampaignId", conversion.getExternalCampaignId());
        payload.put("externalAdgroupId", conversion.getExternalAdgroupId());
        payload.put("externalClickId", conversion.getExternalClickId());
        payload.put("campaignId", conversion.getCampaignId() == null ? null : conversion.getCampaignId().toString());
        payload.put("adgroupId", conversion.getAdgroupId() == null ? null : conversion.getAdgroupId().toString());
        payload.put("offerId", conversion.getOfferId() == null ? null : conversion.getOfferId().toString());
        payload.put("amount", conversion.getAmount() == null ? null : conversion.getAmount().toPlainString());
        payload.put("amountCurrency", conversion.getAmountCurrency());
        payload.put("commissionAmount", conversion.getCommissionAmount() == null ? null : conversion.getCommissionAmount().toPlainString());
        payload.put("commissionCurrency", conversion.getCommissionCurrency());
        payload.put("isTest", conversion.isTest());
        payload.put("receivedAt", conversion.getReceivedAt().toString());
        JsonNode node;
        try {
            node = jsonMapper.valueToTree(payload);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to serialize conversion event payload", exception);
        }
        String dedupeKey = "created".equals(eventType.substring(eventType.lastIndexOf('.') + 1))
                ? "conversion.created:" + conversion.getId()
                : "conversion.status_changed:" + conversion.getId() + ":" + conversion.getStatus().name() + ":" + event.getId();
        outboxEventService.append(new OutboxEvent(eventType, conversion.getWorkspaceId(), "CONVERSION",
                conversion.getId().toString(), node, dedupeKey));
    }

    private void recordQuality(
            UUID workspaceId,
            String trafficSource,
            UUID networkAccountId,
            UUID conversionId,
            UUID webhookEventId,
            String code,
            QualitySeverity severity,
            String message,
            String dedupeKey,
            Instant now
    ) {
        if (dedupeKey != null && qualityEventRepository.existsByWorkspaceIdAndDedupeKey(workspaceId, dedupeKey)) {
            return;
        }
        // data_quality_events.traffic_source_account_id references the 4.4
        // traffic_source_accounts row (NOT the affiliate network account); the
        // postback path leaves it null and identifies the source via entity_id.
        qualityEventRepository.save(DataQualityEvent.create(
                workspaceId, trafficSource, null, null,
                conversionId != null ? "CONVERSION" : "WEBHOOK_EVENT",
                conversionId != null ? conversionId : webhookEventId,
                code, severity, message, null, dedupeKey, now));
    }

    private Map<String, String> parseParams(byte[] body, String rawQuery, String contentType) {
        Map<String, String> params = new LinkedHashMap<>();
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (body != null && body.length > 0) {
            if (type.contains("json")) {
                Map<String, Object> parsed;
                try {
                    parsed = jsonMapper.readValue(body, new TypeReference<Map<String, Object>>() {
                    });
                } catch (RuntimeException exception) {
                    throw new TrackingValidationException("Malformed JSON body.");
                }
                for (Map.Entry<String, Object> entry : parsed.entrySet()) {
                    Object value = entry.getValue();
                    if (value == null || value instanceof Map || value instanceof Collection) {
                        continue;
                    }
                    params.put(entry.getKey(), String.valueOf(value));
                }
            } else {
                parseForm(new String(body, StandardCharsets.UTF_8), params);
            }
        } else if (rawQuery != null && !rawQuery.isBlank()) {
            parseForm(rawQuery, params);
        }
        if (params.isEmpty()) {
            throw new TrackingValidationException("Empty payload.");
        }
        return params;
    }

    private static void parseForm(String raw, Map<String, String> params) {
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int separator = pair.indexOf('=');
            String key = separator < 0 ? pair : pair.substring(0, separator);
            String value = separator < 0 ? "" : pair.substring(separator + 1);
            try {
                key = URLDecoder.decode(key, StandardCharsets.UTF_8);
                value = URLDecoder.decode(value, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException exception) {
                throw new TrackingValidationException("Malformed form body.");
            }
            if (!key.isBlank()) {
                params.put(key, value);
            }
        }
    }
}
