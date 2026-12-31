package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.domain.Ad;
import com.affiliateos.backend.campaign.domain.AdGroup;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignAdMapping;
import com.affiliateos.backend.campaign.domain.LaunchErrorCategory;
import com.affiliateos.backend.campaign.domain.LaunchTask;
import com.affiliateos.backend.campaign.domain.LaunchTaskAction;
import com.affiliateos.backend.campaign.domain.LaunchTaskResult;
import com.affiliateos.backend.campaign.domain.LaunchTaskStatus;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccountStatus;
import com.affiliateos.backend.campaign.infrastructure.AdGroupRepository;
import com.affiliateos.backend.campaign.infrastructure.AdRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignAdMappingRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.LaunchTaskRepository;
import com.affiliateos.backend.campaign.infrastructure.LaunchTaskResultRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceAccountRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * ads_front machine integration (R3-03: ads_front is the single external executor
 * in Phase A). 4.4 owns task state, claim leases, idempotency keys/digests and
 * immutable results; 4.4 never calls Google Ads itself.
 */
@Service
public class AdsFrontIntegrationService {

    public static final Duration CLAIM_LEASE = Duration.ofSeconds(60);
    private static final Pattern EXTERNAL_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern EXTERNAL_ACCOUNT = Pattern.compile("^[0-9]{4,33}$");
    private static final int MAX_ERROR_CODE = 60;
    private static final int MAX_ERROR_SUMMARY = 500;
    private static final int MAX_LIST_TASKS = 100;
    private static final int MAX_SUMMARY_BYTES = 16 * 1024;

    public record ClaimResult(LaunchTaskView task, String claimToken) {
    }

    private final TrafficSourceAccountRepository accountRepository;
    private final LaunchTaskRepository launchTaskRepository;
    private final LaunchTaskResultRepository resultRepository;
    private final CampaignRepository campaignRepository;
    private final AdGroupRepository adGroupRepository;
    private final AdRepository adRepository;
    private final CampaignAdMappingRepository mappingRepository;
    private final WorkspaceLookup workspaceLookup;
    private final AuditLogService auditLogService;
    private final LaunchPayloadBuilder payloadBuilder;
    private final JsonMapper jsonMapper;

    public AdsFrontIntegrationService(
            TrafficSourceAccountRepository accountRepository,
            LaunchTaskRepository launchTaskRepository,
            LaunchTaskResultRepository resultRepository,
            CampaignRepository campaignRepository,
            AdGroupRepository adGroupRepository,
            AdRepository adRepository,
            CampaignAdMappingRepository mappingRepository,
            WorkspaceLookup workspaceLookup,
            AuditLogService auditLogService,
            LaunchPayloadBuilder payloadBuilder,
            JsonMapper jsonMapper
    ) {
        this.accountRepository = accountRepository;
        this.launchTaskRepository = launchTaskRepository;
        this.resultRepository = resultRepository;
        this.campaignRepository = campaignRepository;
        this.adGroupRepository = adGroupRepository;
        this.adRepository = adRepository;
        this.mappingRepository = mappingRepository;
        this.workspaceLookup = workspaceLookup;
        this.auditLogService = auditLogService;
        this.payloadBuilder = payloadBuilder;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(readOnly = true)
    public List<LaunchTaskView> listTasks(String rawToken, String rawStatus, UUID campaignId) {
        TrafficSourceAccount account = authenticate(rawToken);
        Set<LaunchTaskStatus> statuses;
        if (rawStatus == null || rawStatus.isBlank()) {
            statuses = Set.of(LaunchTaskStatus.QUEUED, LaunchTaskStatus.CLAIMED, LaunchTaskStatus.EXECUTING);
        } else {
            try {
                statuses = Set.of(LaunchTaskStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException exception) {
                throw new CampaignValidationException("status filter is invalid.");
            }
        }
        return launchTaskRepository
                .findAllByWorkspaceIdAndTrafficSourceAccountIdAndStatusInOrderByCreatedAtAsc(
                        account.getWorkspaceId(), account.getId(), statuses)
                .stream()
                .filter(task -> campaignId == null || campaignId.equals(task.getCampaignId()))
                .limit(MAX_LIST_TASKS)
                .map(LaunchTaskView::from)
                .toList();
    }

    @Transactional(noRollbackFor = InvalidLaunchTaskStateException.class)
    public ClaimResult claim(String rawToken, UUID taskId) {
        TrafficSourceAccount account = authenticate(rawToken);
        workspaceLookup.lockForUpdate(account.getWorkspaceId())
                .orElseThrow(WorkspaceAccessDeniedException::new);
        LaunchTask task = ownedTaskForUpdate(account, taskId);
        Instant now = Instant.now();
        if (task.isLeaseExpired(now) && task.getAttempt() >= LaunchTask.MAX_ATTEMPTS) {
            // P1-1: exhausted lease -> DEAD + immutable error result, never claimable again.
            task.markDeadOnLeaseExpired("TIMEOUT", "TIMEOUT",
                    "Launch task lease expired after max attempts", now);
            launchTaskRepository.saveAndFlush(task);
            resultRepository.save(LaunchTaskResult.create(
                    account.getWorkspaceId(), task.getId(), account.getExternalAccountId(), null,
                    List.of(), List.of(), null, null, null, null, null,
                    "TIMEOUT", "TIMEOUT", null, task.getStartedAt(), now));
            throw new InvalidLaunchTaskStateException();
        }
        if (task.isTerminal()) {
            throw new InvalidLaunchTaskStateException();
        }
        String claimToken = IntegrationTokens.generate();
        try {
            task.claim(claimToken, now.plus(CLAIM_LEASE), now);
        } catch (IllegalStateException exception) {
            throw new InvalidLaunchTaskStateException();
        }
        launchTaskRepository.saveAndFlush(task);
        return new ClaimResult(LaunchTaskView.from(task), claimToken);
    }

    @Transactional
    public LaunchTaskView submitResult(String rawToken, UUID taskId, LaunchResultCommand command) {
        if (command == null) {
            throw new CampaignValidationException("Request body is required.");
        }
        TrafficSourceAccount account = authenticate(rawToken);
        workspaceLookup.lockForUpdate(account.getWorkspaceId())
                .orElseThrow(WorkspaceAccessDeniedException::new);
        LaunchTask task = ownedTaskForUpdate(account, taskId);
        if (task.getStatus() == LaunchTaskStatus.SUCCEEDED) {
            // 4.4 §17.6/§17.7: an identical replay of the immutable success result is a 200 no-op
            // (no new result row, no mapping write, no audit); any other callback on a terminal task
            // is an invalid state (payload difference is rejected as 1:1 immutable).
            if (command.success() == null) {
                throw new CampaignValidationException("success is required.");
            }
            if (Boolean.TRUE.equals(command.success()) && isIdempotentReplay(account, task, command)) {
                return LaunchTaskView.from(task);
            }
            throw new InvalidLaunchTaskStateException();
        }
        if (task.getStatus() != LaunchTaskStatus.CLAIMED && task.getStatus() != LaunchTaskStatus.EXECUTING) {
            throw new InvalidLaunchTaskStateException();
        }
        if (command.claimToken() == null || command.claimToken().isBlank()) {
            throw new InvalidLaunchTaskStateException();
        }
        try {
            task.requireClaimToken(command.claimToken());
        } catch (IllegalStateException exception) {
            throw new InvalidLaunchTaskStateException();
        }
        if (command.success() == null) {
            throw new CampaignValidationException("success is required.");
        }
        validateCallbackPayload(command);
        Instant now = Instant.now();
        if (Boolean.TRUE.equals(command.success())) {
            applySuccess(account, task, command, now);
        } else {
            applyFailure(account, task, command, now);
        }
        return LaunchTaskView.from(task);
    }

    private void applySuccess(
            TrafficSourceAccount account,
            LaunchTask task,
            LaunchResultCommand command,
            Instant now
    ) {
        String customerId = account.getExternalAccountId();
        String externalAccountId = command.externalAccountId() == null || command.externalAccountId().isBlank()
                ? customerId
                : command.externalAccountId().trim().replace("-", "");
        if (!customerId.equals(externalAccountId)) {
            throw new CampaignValidationException("externalAccountId must match the integration token account.");
        }
        String externalCampaignId = command.externalCampaignId();
        if (externalCampaignId == null || !EXTERNAL_ID.matcher(externalCampaignId.trim()).matches()) {
            throw new CampaignValidationException("externalCampaignId is invalid.");
        }
        externalCampaignId = externalCampaignId.trim();
        String finalUrl = command.finalUrl();
        if (finalUrl == null || finalUrl.isBlank() || finalUrl.length() > 2048
                || !finalUrl.trim().matches("(?i)^https?://.*")) {
            throw new CampaignValidationException("finalUrl must be http(s) and at most 2048 characters.");
        }
        finalUrl = finalUrl.trim();
        payloadBuilder.validateRenderedTemplate(command.trackingTemplate(), customerId);

        Campaign campaign = campaignRepository.findByIdAndWorkspaceIdForUpdate(task.getCampaignId(),
                account.getWorkspaceId()).orElseThrow(CampaignNotFoundException::new);
        if (campaign.getStatus() != com.affiliateos.backend.campaign.domain.CampaignStatus.DRAFT) {
            throw new InvalidCampaignStateException();
        }

        Set<UUID> payloadGroupIds = new LinkedHashSet<>();
        Object rawGroups = task.getPayload() == null ? null : task.getPayload().get("adGroups");
        if (rawGroups instanceof List<?> groupList) {
            for (Object entry : groupList) {
                if (entry instanceof Map<?, ?> map && map.get("adGroupId") != null) {
                    payloadGroupIds.add(UUID.fromString(String.valueOf(map.get("adGroupId"))));
                }
            }
        }
        if (payloadGroupIds.isEmpty()) {
            throw new LaunchPayloadIncompleteException();
        }
        Map<UUID, String> groupBindings = new LinkedHashMap<>();
        if (command.externalAdGroups() == null || command.externalAdGroups().isEmpty()) {
            throw new CampaignValidationException("externalAdGroups is required.");
        }
        for (LaunchResultCommand.AdGroupBinding binding : command.externalAdGroups()) {
            if (binding == null || binding.adGroupId() == null
                    || binding.externalAdGroupId() == null
                    || !EXTERNAL_ID.matcher(binding.externalAdGroupId().trim()).matches()) {
                throw new CampaignValidationException("externalAdGroups contains an invalid binding.");
            }
            if (!payloadGroupIds.contains(binding.adGroupId())) {
                throw new CampaignValidationException("externalAdGroups references an unknown ad group.");
            }
            if (groupBindings.put(binding.adGroupId(), binding.externalAdGroupId().trim()) != null) {
                throw new CampaignValidationException("externalAdGroups contains duplicate ad groups.");
            }
            AdGroup group = adGroupRepository.findByIdAndWorkspaceId(binding.adGroupId(), account.getWorkspaceId())
                    .orElseThrow(AdGroupNotFoundException::new);
            if (!group.getCampaignId().equals(campaign.getId())) {
                throw new AdGroupNotFoundException();
            }
            if (group.getStatus() != com.affiliateos.backend.campaign.domain.AdGroupStatus.DRAFT
                    && group.getStatus() != com.affiliateos.backend.campaign.domain.AdGroupStatus.ACTIVE) {
                throw new InvalidAdGroupStateException();
            }
        }
        if (!groupBindings.keySet().containsAll(payloadGroupIds)) {
            throw new CampaignValidationException("externalAdGroups must cover every ad group in the launch payload.");
        }

        List<Object> externalAdgroupIds = new ArrayList<>();
        Set<String> usedExternalGroups = new LinkedHashSet<>();
        for (Map.Entry<UUID, String> entry : groupBindings.entrySet()) {
            if (!usedExternalGroups.add(entry.getValue())) {
                throw new CampaignValidationException("externalAdGroups contains duplicate external ids.");
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("adGroupId", entry.getKey().toString());
            item.put("externalAdGroupId", entry.getValue());
            externalAdgroupIds.add(item);
        }

        List<Object> externalAdIds = new ArrayList<>();
        Map<UUID, String> adExternalByInternal = new LinkedHashMap<>();
        if (command.externalAds() != null) {
            for (LaunchResultCommand.AdBinding binding : command.externalAds()) {
                if (binding == null || binding.adId() == null || binding.externalAdId() == null
                        || !EXTERNAL_ID.matcher(binding.externalAdId().trim()).matches()) {
                    throw new CampaignValidationException("externalAds contains an invalid binding.");
                }
                Ad ad = adRepository.findByIdAndWorkspaceId(binding.adId(), account.getWorkspaceId())
                        .orElseThrow(CampaignNotFoundException::new);
                if (!ad.getCampaignId().equals(campaign.getId()) || !groupBindings.containsKey(ad.getAdgroupId())) {
                    throw new CampaignValidationException("externalAds references an ad outside the launch payload.");
                }
                if (ad.getStatus() != com.affiliateos.backend.campaign.domain.AdStatus.DRAFT
                        && ad.getStatus() != com.affiliateos.backend.campaign.domain.AdStatus.ACTIVE) {
                    throw new CampaignValidationException("ad cannot be activated in its current status.");
                }
                if (adExternalByInternal.put(ad.getId(), binding.externalAdId().trim()) != null) {
                    throw new CampaignValidationException("externalAds contains duplicate ads.");
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("adId", ad.getId().toString());
                item.put("externalAdId", binding.externalAdId().trim());
                externalAdIds.add(item);
            }
        }

        Instant startedAt = parseInstant(command.startedAt(), "startedAt");
        Instant finishedAt = parseInstant(command.finishedAt(), "finishedAt");

        // Verify mapping conflicts before writing anything (all-or-nothing in this transaction).
        assertMappingAvailable(account, externalCampaignId, "", "", campaign.getId(), null, null);
        for (Map.Entry<UUID, String> entry : groupBindings.entrySet()) {
            assertMappingAvailable(account, externalCampaignId, entry.getValue(), "", campaign.getId(),
                    entry.getKey(), null);
        }
        for (Map.Entry<UUID, String> entry : adExternalByInternal.entrySet()) {
            Ad ad = adRepository.findByIdAndWorkspaceId(entry.getKey(), account.getWorkspaceId()).orElseThrow();
            assertMappingAvailable(account, externalCampaignId, groupBindings.get(ad.getAdgroupId()),
                    entry.getValue(), campaign.getId(), ad.getAdgroupId(), ad.getId());
        }

        upsertMapping(account, externalCampaignId, "", "", campaign, null, null);
        for (Map.Entry<UUID, String> entry : groupBindings.entrySet()) {
            upsertMapping(account, externalCampaignId, entry.getValue(), "", campaign, entry.getKey(), null);
        }
        for (Map.Entry<UUID, String> entry : adExternalByInternal.entrySet()) {
            Ad ad = adRepository.findByIdAndWorkspaceId(entry.getKey(), account.getWorkspaceId()).orElseThrow();
            upsertMapping(account, externalCampaignId, groupBindings.get(ad.getAdgroupId()), entry.getValue(),
                    campaign, ad.getAdgroupId(), ad.getId());
        }

        resultRepository.save(LaunchTaskResult.create(
                account.getWorkspaceId(), task.getId(), customerId, externalCampaignId,
                externalAdgroupIds, externalAdIds, finalUrl, command.trackingTemplate(),
                command.requestSummary(), command.responseSummary(), command.httpStatus(),
                null, null, command.rawHash(), startedAt, finishedAt));

        try {
            campaign.activateOnLaunchResult();
        } catch (IllegalStateException exception) {
            throw new InvalidCampaignStateException();
        }
        campaignRepository.saveAndFlush(campaign);
        for (UUID groupId : groupBindings.keySet()) {
            AdGroup group = adGroupRepository.findByIdAndWorkspaceId(groupId, account.getWorkspaceId())
                    .orElseThrow(AdGroupNotFoundException::new);
            try {
                group.activateOnLaunchResult();
            } catch (IllegalStateException exception) {
                throw new InvalidAdGroupStateException();
            }
            adGroupRepository.saveAndFlush(group);
        }
        for (UUID adId : adExternalByInternal.keySet()) {
            Ad ad = adRepository.findByIdAndWorkspaceId(adId, account.getWorkspaceId()).orElseThrow();
            try {
                ad.activateOnLaunchResult();
            } catch (IllegalStateException exception) {
                throw new CampaignValidationException("ad cannot be activated in its current status.");
            }
            adRepository.saveAndFlush(ad);
        }
        task.markSucceeded(command.claimToken(), now);
        launchTaskRepository.saveAndFlush(task);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("googleAdsCustomerId", customerId);
        metadata.put("googleAdsCampaignId", externalCampaignId);
        metadata.put("adGroupCount", groupBindings.size());
        auditLogService.recordSuccess(task.getCreatedBy(), account.getWorkspaceId(),
                "CAMPAIGN_GOOGLE_ADS_REGISTERED", "CAMPAIGN", campaign.getId().toString(), metadata);
    }

    private void applyFailure(
            TrafficSourceAccount account,
            LaunchTask task,
            LaunchResultCommand command,
            Instant now
    ) {
        String category = command.errorCategory() == null || command.errorCategory().isBlank()
                ? "PERMANENT_FAILURE"
                : command.errorCategory().trim().toUpperCase(Locale.ROOT);
        LaunchErrorCategory parsed = LaunchErrorCategory.fromCode(category)
                .orElseThrow(() -> new CampaignValidationException("errorCategory is invalid."));
        String errorCode = command.errorCode() == null || command.errorCode().isBlank()
                ? category
                : command.errorCode().trim().toUpperCase(Locale.ROOT);
        String errorSummary = command.errorSummary();
        boolean retryable = parsed.defaultRetryable() && !parsed.immediateDead();
        try {
            task.markFailure(command.claimToken(), category, errorCode, errorSummary, retryable, now);
        } catch (IllegalStateException exception) {
            throw new InvalidLaunchTaskStateException();
        }
        if (task.isTerminal()) {
            resultRepository.save(LaunchTaskResult.create(
                    account.getWorkspaceId(), task.getId(), account.getExternalAccountId(),
                    command.externalCampaignId(), List.of(), List.of(), null, null,
                    command.requestSummary(), command.responseSummary(), command.httpStatus(),
                    category, truncate(errorCode, MAX_ERROR_CODE), command.rawHash(),
                    parseInstant(command.startedAt(), "startedAt"),
                    parseInstant(command.finishedAt(), "finishedAt")));
        }
        launchTaskRepository.saveAndFlush(task);
    }

    private void assertMappingAvailable(
            TrafficSourceAccount account,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            UUID campaignId,
            UUID adgroupId,
            UUID adId
    ) {
        var existing = mappingRepository
                .findByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndExternalCampaignIdAndExternalAdgroupIdAndExternalAdId(
                        account.getWorkspaceId(), "GOOGLE_ADS", account.getExternalAccountId(),
                        externalCampaignId, externalAdgroupId, externalAdId);
        if (existing.isPresent()) {
            CampaignAdMapping mapping = existing.get();
            if (!mapping.getCampaignId().equals(campaignId)
                    || !Objects.equals(mapping.getAdgroupId(), adgroupId)
                    || !Objects.equals(mapping.getAdId(), adId)) {
                throw new CampaignMappingConflictException();
            }
            return;
        }
        if (mappingRepository
                .existsByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndExternalCampaignIdAndExternalAdgroupIdAndExternalAdIdAndCampaignIdNot(
                        account.getWorkspaceId(), "GOOGLE_ADS", account.getExternalAccountId(),
                        externalCampaignId, externalAdgroupId, externalAdId, campaignId)) {
            throw new CampaignMappingConflictException();
        }
    }

    private void upsertMapping(
            TrafficSourceAccount account,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            Campaign campaign,
            UUID adgroupId,
            UUID adId
    ) {
        var existing = mappingRepository
                .findByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndExternalCampaignIdAndExternalAdgroupIdAndExternalAdId(
                        account.getWorkspaceId(), "GOOGLE_ADS", account.getExternalAccountId(),
                        externalCampaignId, externalAdgroupId, externalAdId);
        if (existing.isPresent()) {
            CampaignAdMapping mapping = existing.get();
            mapping.applyExternalStatus(null, null, Instant.now());
            mappingRepository.saveAndFlush(mapping);
            return;
        }
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                account.getWorkspaceId(), "GOOGLE_ADS", account.getExternalAccountId(),
                externalCampaignId, externalAdgroupId, externalAdId,
                campaign.getId(), adgroupId, adId, campaign.getOfferId(), campaign.getCountry()));
    }

    private boolean isIdempotentReplay(TrafficSourceAccount account, LaunchTask task, LaunchResultCommand command) {
        LaunchTaskResult existing = resultRepository
                .findByWorkspaceIdAndTaskId(account.getWorkspaceId(), task.getId()).orElse(null);
        if (existing == null) {
            return false;
        }
        String customerId = account.getExternalAccountId();
        String externalAccountId = command.externalAccountId() == null || command.externalAccountId().isBlank()
                ? customerId
                : command.externalAccountId().trim().replace("-", "");
        if (!customerId.equals(externalAccountId)) {
            return false;
        }
        String externalCampaignId = command.externalCampaignId() == null ? null : command.externalCampaignId().trim();
        if (externalCampaignId == null || !externalCampaignId.equals(existing.getExternalCampaignId())) {
            return false;
        }
        String finalUrl = command.finalUrl() == null ? null : command.finalUrl().trim();
        if (!Objects.equals(finalUrl, existing.getFinalUrl())) {
            return false;
        }
        if (!Objects.equals(command.trackingTemplate(), existing.getTrackingTemplate())) {
            return false;
        }
        String rawHash = command.rawHash() == null ? null : command.rawHash().trim();
        if (!Objects.equals(rawHash, existing.getRawHash())) {
            return false;
        }
        if (!Objects.equals(command.httpStatus(), existing.getHttpStatus())) {
            return false;
        }
        if (!Objects.equals(command.requestSummary(), existing.getRequestSummary())) {
            return false;
        }
        if (!Objects.equals(command.responseSummary(), existing.getResponseSummary())) {
            return false;
        }
        return sameGroupBindings(existing.getExternalAdgroupIds(), command.externalAdGroups())
                && sameAdBindings(existing.getExternalAdIds(), command.externalAds());
    }

    private static boolean sameGroupBindings(List<Object> stored, List<LaunchResultCommand.AdGroupBinding> incoming) {
        Map<String, String> storedMap = new LinkedHashMap<>();
        if (stored != null) {
            for (Object entry : stored) {
                if (entry instanceof Map<?, ?> map) {
                    storedMap.put(String.valueOf(map.get("adGroupId")),
                            String.valueOf(map.get("externalAdGroupId")));
                }
            }
        }
        Map<String, String> incomingMap = new LinkedHashMap<>();
        if (incoming != null) {
            for (LaunchResultCommand.AdGroupBinding binding : incoming) {
                if (binding == null || binding.adGroupId() == null || binding.externalAdGroupId() == null) {
                    return false;
                }
                if (incomingMap.put(binding.adGroupId().toString(), binding.externalAdGroupId().trim()) != null) {
                    return false;
                }
            }
        }
        return storedMap.equals(incomingMap);
    }

    private static boolean sameAdBindings(List<Object> stored, List<LaunchResultCommand.AdBinding> incoming) {
        Map<String, String> storedMap = new LinkedHashMap<>();
        if (stored != null) {
            for (Object entry : stored) {
                if (entry instanceof Map<?, ?> map) {
                    storedMap.put(String.valueOf(map.get("adId")), String.valueOf(map.get("externalAdId")));
                }
            }
        }
        Map<String, String> incomingMap = new LinkedHashMap<>();
        if (incoming != null) {
            for (LaunchResultCommand.AdBinding binding : incoming) {
                if (binding == null || binding.adId() == null || binding.externalAdId() == null) {
                    return false;
                }
                if (incomingMap.put(binding.adId().toString(), binding.externalAdId().trim()) != null) {
                    return false;
                }
            }
        }
        return storedMap.equals(incomingMap);
    }

    private void validateCallbackPayload(LaunchResultCommand command) {
        if (command.httpStatus() != null && (command.httpStatus() < 100 || command.httpStatus() > 599)) {
            throw new CampaignValidationException("httpStatus must be between 100 and 599.");
        }
        if (command.rawHash() != null && !command.rawHash().isBlank()
                && !command.rawHash().trim().matches("^[0-9a-fA-F]{64}$")) {
            throw new CampaignValidationException("rawHash must be a 64-character hex digest.");
        }
        validateSummary(command.requestSummary(), "requestSummary");
        validateSummary(command.responseSummary(), "responseSummary");
    }

    private void validateSummary(Map<String, Object> summary, String field) {
        if (summary == null) {
            return;
        }
        try {
            String json = jsonMapper.writeValueAsString(summary);
            if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_SUMMARY_BYTES) {
                throw new CampaignValidationException(field + " exceeds 16 KB.");
            }
        } catch (CampaignValidationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new CampaignValidationException(field + " must be a JSON object.");
        }
    }

    private LaunchTask ownedTaskForUpdate(TrafficSourceAccount account, UUID taskId) {
        LaunchTask task = launchTaskRepository.findByIdAndWorkspaceIdForUpdate(taskId, account.getWorkspaceId())
                .orElseThrow(LaunchTaskNotFoundException::new);
        if (!Objects.equals(task.getTrafficSourceAccountId(), account.getId())) {
            throw new LaunchTaskNotFoundException();
        }
        return task;
    }

    private TrafficSourceAccount authenticate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IntegrationAuthenticationException();
        }
        String normalized = rawToken.trim();
        String hash;
        try {
            hash = IntegrationTokens.hash(normalized);
        } catch (IllegalArgumentException exception) {
            throw new IntegrationAuthenticationException();
        }
        return accountRepository.findByPushTokenHash(hash)
                .filter(account -> account.getStatus() == TrafficSourceAccountStatus.ACTIVE)
                .orElseThrow(IntegrationAuthenticationException::new);
    }

    private static Instant parseInstant(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException exception) {
            throw new CampaignValidationException(field + " must be an ISO-8601 instant.");
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
