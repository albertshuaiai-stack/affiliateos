package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.commission.domain.CommissionCurrentState;
import com.affiliateos.backend.commission.domain.CommissionCurrentStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryType;
import com.affiliateos.backend.commission.domain.CommissionOrigin;
import com.affiliateos.backend.commission.domain.CommissionPlatformObservation;
import com.affiliateos.backend.commission.domain.CommissionStatusHistory;
import com.affiliateos.backend.commission.domain.CommissionTransaction;
import com.affiliateos.backend.commission.domain.ObservationSourceKind;
import com.affiliateos.backend.commission.domain.ObservationStatus;
import com.affiliateos.backend.commission.infrastructure.CommissionCurrentStateRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionPlatformObservationRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionStatusHistoryRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 4.7 immutable ledger core: platform observations (fingerprint idempotent), append-only
 * ledger entries (PLATFORM_COMMISSION/REVERSAL for platform status changes) and the
 * current-state projection maintained in the same transaction. 4.7.3a.
 */
@Service
public class CommissionLedgerService {

    private final CommissionPlatformObservationRepository observationRepository;
    private final CommissionTransactionRepository transactionRepository;
    private final CommissionCurrentStateRepository stateRepository;
    private final CommissionStatusHistoryRepository historyRepository;
    private final Clock clock;

    public CommissionLedgerService(
            CommissionPlatformObservationRepository observationRepository,
            CommissionTransactionRepository transactionRepository,
            CommissionCurrentStateRepository stateRepository,
            CommissionStatusHistoryRepository historyRepository,
            Clock clock
    ) {
        this.observationRepository = observationRepository;
        this.transactionRepository = transactionRepository;
        this.stateRepository = stateRepository;
        this.historyRepository = historyRepository;
        this.clock = clock;
    }

    public record ObservationCommand(
            UUID conversionId, UUID offerId, UUID campaignId, UUID networkAccountId,
            ObservationStatus observedStatus, BigDecimal rawAmount, String rawCurrency,
            BigDecimal rawCommissionAmount, String rawCommissionCurrency,
            Instant conversionTime, LocalDate campaignLocalDate, LocalDate metricDate,
            ObservationSourceKind sourceKind, String sourceEventId, UUID sourceWebhookEventId) {
    }

    public record IngestResult(UUID observationId, boolean duplicate) {
    }

    public record RebuildResult(int rebuilt, int mismatches) {
    }

    @Transactional
    public IngestResult ingestObservation(UUID workspaceId, ObservationCommand command) {
        if (workspaceId == null || command == null || command.conversionId() == null || command.offerId() == null
                || command.networkAccountId() == null || command.observedStatus() == null
                || command.conversionTime() == null || command.sourceKind() == null) {
            throw new CommissionValidationException("required observation fields are missing.");
        }
        String currency = normalizeCurrency(command.rawCurrency(), "rawCurrency");
        String commissionCurrency = normalizeCurrency(command.rawCommissionCurrency(), "rawCommissionCurrency");
        validateAmount(command.rawAmount(), "rawAmount");
        validateAmount(command.rawCommissionAmount(), "rawCommissionAmount");
        String fingerprint = CommissionHashes.observationFingerprint(command.conversionId(),
                command.observedStatus(), plain(command.rawCommissionAmount()), commissionCurrency,
                command.sourceEventId());
        if (observationRepository.findByWorkspaceIdAndObservationFingerprint(workspaceId, fingerprint).isPresent()) {
            return new IngestResult(null, true);
        }
        LocalDate metricDate = command.metricDate() != null ? command.metricDate()
                : (command.campaignLocalDate() != null ? command.campaignLocalDate()
                : command.conversionTime().atZone(ZoneOffset.UTC).toLocalDate());
        Instant now = clock.instant();
        CommissionPlatformObservation obs = new CommissionPlatformObservation();
        obs.setId(UUID.randomUUID());
        obs.setWorkspaceId(workspaceId);
        obs.setConversionId(command.conversionId());
        obs.setOfferId(command.offerId());
        obs.setCampaignId(command.campaignId());
        obs.setNetworkAccountId(command.networkAccountId());
        obs.setObservedStatus(command.observedStatus());
        obs.setRawAmount(command.rawAmount());
        obs.setRawCurrency(currency);
        obs.setRawCommissionAmount(command.rawCommissionAmount());
        obs.setRawCommissionCurrency(commissionCurrency);
        obs.setConversionTime(command.conversionTime());
        obs.setCampaignLocalDate(command.campaignLocalDate());
        obs.setMetricDate(metricDate);
        obs.setSourceKind(command.sourceKind());
        obs.setSourceEventId(command.sourceEventId());
        obs.setSourceWebhookEventId(command.sourceWebhookEventId());
        obs.setObservationFingerprint(fingerprint);
        obs.setEffectiveAt(command.conversionTime());
        obs.setRecordedAt(now);
        obs.setObservedAt(now);
        obs.setCreatedAt(now);
        observationRepository.saveAndFlush(obs);
        applyObservation(workspaceId, obs, now);
        return new IngestResult(obs.getId(), false);
    }

    private void applyObservation(UUID workspaceId, CommissionPlatformObservation obs, Instant now) {
        List<CommissionTransaction> entries = transactionRepository
                .findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(workspaceId, obs.getConversionId());
        CommissionTransaction lastPlatform = lastOf(entries, CommissionEntryType.PLATFORM_COMMISSION);
        int nextSeq = entries.isEmpty() ? 1 : entries.get(entries.size() - 1).getEntrySeq() + 1;
        CommissionEntryStatus status = switch (obs.getObservedStatus()) {
            case PENDING -> CommissionEntryStatus.PENDING;
            case APPROVED -> CommissionEntryStatus.APPROVED;
            case REJECTED -> CommissionEntryStatus.REJECTED;
            case REVERSED -> null;
        };
        if (status != null) {
            BigDecimal amount = obs.getRawCommissionAmount() == null ? BigDecimal.ZERO : obs.getRawCommissionAmount();
            String currency = obs.getRawCommissionCurrency() == null ? "XXX" : obs.getRawCommissionCurrency();
            boolean unchanged = lastPlatform != null && lastPlatform.getStatus() == status
                    && lastPlatform.getAmount().compareTo(amount) == 0
                    && Objects.equals(lastPlatform.getCurrency(), currency);
            if (!unchanged) {
                CommissionTransaction entry = newEntry(workspaceId, obs, nextSeq);
                entry.setEntryType(CommissionEntryType.PLATFORM_COMMISSION);
                entry.setStatus(status);
                entry.setOrigin(CommissionOrigin.PLATFORM);
                entry.setAmount(amount);
                entry.setCurrency(currency);
                entry.setBaseAmount(obs.getRawAmount());
                entry.setBaseCurrency(obs.getRawCurrency());
                entry.setReasonCode("PLATFORM_STATUS_CHANGE");
                transactionRepository.saveAndFlush(entry);
            }
        } else {
            CommissionTransaction approved = null;
            boolean alreadyReversed = false;
            for (CommissionTransaction e : entries) {
                if (e.getEntryType() == CommissionEntryType.PLATFORM_COMMISSION && e.getStatus() == CommissionEntryStatus.APPROVED) {
                    approved = e;
                }
                if (e.getEntryType() == CommissionEntryType.REVERSAL && e.getOrigin() == CommissionOrigin.PLATFORM) {
                    alreadyReversed = true;
                }
            }
            if (approved != null && !alreadyReversed) {
                CommissionTransaction reversal = newEntry(workspaceId, obs, nextSeq);
                reversal.setEntryType(CommissionEntryType.REVERSAL);
                reversal.setStatus(CommissionEntryStatus.POSTED);
                reversal.setOrigin(CommissionOrigin.PLATFORM);
                reversal.setAmount(approved.getAmount().negate());
                reversal.setCurrency(approved.getCurrency());
                reversal.setMetricDate(approved.getMetricDate());
                reversal.setTargetEntryId(approved.getId());
                reversal.setReasonCode("PLATFORM_REVERSED");
                transactionRepository.saveAndFlush(reversal);
            }
        }
        refreshProjection(workspaceId, obs.getConversionId(), obs.getConversionTime(), now, false);
    }

    private CommissionTransaction newEntry(UUID workspaceId, CommissionPlatformObservation obs, int seq) {
        CommissionTransaction entry = new CommissionTransaction();
        entry.setId(UUID.randomUUID());
        entry.setWorkspaceId(workspaceId);
        entry.setConversionId(obs.getConversionId());
        entry.setOfferId(obs.getOfferId());
        entry.setCampaignId(obs.getCampaignId());
        entry.setNetworkAccountId(obs.getNetworkAccountId());
        entry.setEntrySeq(seq);
        entry.setMetricDate(obs.getMetricDate());
        entry.setOccurredAt(obs.getConversionTime());
        entry.setPlatformObservationId(obs.getId());
        entry.setIdempotencyKey("observation:" + obs.getId());
        entry.setEffectiveAt(obs.getConversionTime());
        entry.setRecordedAt(clock.instant());
        entry.setCreatedAt(clock.instant());
        return entry;
    }

    private static CommissionTransaction lastOf(List<CommissionTransaction> entries, CommissionEntryType type) {
        CommissionTransaction last = null;
        for (CommissionTransaction e : entries) {
            if (e.getEntryType() == type && (last == null || e.getEntrySeq() > last.getEntrySeq())) {
                last = e;
            }
        }
        return last;
    }

    private void refreshProjection(UUID workspaceId, UUID conversionId, Instant occurredAt, Instant now, boolean rebuild) {
        List<CommissionTransaction> entries = transactionRepository
                .findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(workspaceId, conversionId);
        CommissionTransaction lastPlatform = lastOf(entries, CommissionEntryType.PLATFORM_COMMISSION);
        if (lastPlatform == null) {
            return;
        }
        CommissionTransaction lastEntry = entries.get(entries.size() - 1);
        CommissionTransaction reversal = null;
        BigDecimal adjustmentSum = BigDecimal.ZERO;
        BigDecimal reversedSum = BigDecimal.ZERO;
        for (CommissionTransaction e : entries) {
            if (e.getEntryType() == CommissionEntryType.ADJUSTMENT && e.getStatus() == CommissionEntryStatus.POSTED) {
                adjustmentSum = adjustmentSum.add(e.getAmount());
            }
            if (e.getEntryType() == CommissionEntryType.REVERSAL && e.getStatus() == CommissionEntryStatus.POSTED) {
                reversedSum = reversedSum.add(e.getAmount().negate());
                if (e.getOrigin() == CommissionOrigin.PLATFORM) {
                    reversal = e;
                }
            }
        }
        CommissionCurrentStatus status = mapStatus(lastPlatform.getStatus());
        if (reversal != null) {
            status = CommissionCurrentStatus.REVERSED;
        }
        CommissionCurrentState state = stateRepository.findByWorkspaceIdAndConversionId(workspaceId, conversionId).orElse(null);
        boolean existed = state != null;
        CommissionCurrentStatus previous = existed ? state.getStatus() : null;
        if (!existed) {
            state = new CommissionCurrentState();
            state.setId(UUID.randomUUID());
            state.setWorkspaceId(workspaceId);
            state.setConversionId(conversionId);
            state.setOfferId(lastPlatform.getOfferId());
            state.setCampaignId(lastPlatform.getCampaignId());
            state.setNetworkAccountId(lastPlatform.getNetworkAccountId());
            state.setRebuildVersion(1);
        }
        boolean changed = rebuild || previous != status
                || state.getAmount() == null || state.getAmount().compareTo(lastPlatform.getAmount()) != 0
                || !Objects.equals(state.getCurrency(), lastPlatform.getCurrency())
                || !Objects.equals(state.getLatestEntryId(), lastEntry.getId());
        state.setStatus(status);
        state.setAmount(lastPlatform.getAmount());
        state.setCurrency(lastPlatform.getCurrency());
        state.setMetricDate(lastPlatform.getMetricDate());
        state.setOccurredAt(occurredAt);
        state.setApprovedAt(lastPlatform.getStatus() == CommissionEntryStatus.APPROVED ? lastPlatform.getOccurredAt() : null);
        state.setReversedAt(reversal != null ? reversal.getOccurredAt() : null);
        state.setLatestEntryId(lastEntry.getId());
        state.setLatestPlatformEntryId(lastPlatform.getId());
        state.setAdjustmentApprovedAmount(adjustmentSum);
        state.setReversedAmount(reversedSum);
        List<String> flags = new ArrayList<>();
        if (lastPlatform.getAmount().compareTo(BigDecimal.ZERO) == 0) {
            flags.add("MISSING_PLATFORM_COMMISSION");
        }
        state.setFlags(flags);
        if (rebuild && existed) {
            state.setRebuildVersion(state.getRebuildVersion() + 1);
        }
        state.setUpdatedAt(now);
        stateRepository.saveAndFlush(state);
        if (!existed || previous != status) {
            CommissionStatusHistory history = new CommissionStatusHistory();
            history.setId(UUID.randomUUID());
            history.setWorkspaceId(workspaceId);
            history.setConversionId(conversionId);
            history.setFromStatus(previous == null ? null : previous.name());
            history.setToStatus(status.name());
            history.setCausedByEntryId(lastEntry.getId());
            history.setReasonCode("PLATFORM_STATUS_CHANGE");
            history.setOccurredAt(occurredAt);
            history.setEffectiveAt(occurredAt);
            history.setRecordedAt(now);
            history.setCreatedAt(now);
            historyRepository.saveAndFlush(history);
        }
    }

    /** Rebuild projections from observations/ledger (no ledger writes; rebuild_version increments). */
    @Transactional
    public RebuildResult rebuildProjection(UUID workspaceId, UUID conversionId, LocalDate dateFrom, LocalDate dateTo) {
        Instant now = clock.instant();
        List<CommissionPlatformObservation> observations = observationRepository
                .findAllByWorkspaceIdOrderByCreatedAtAsc(workspaceId);
        Set<UUID> conversions = new LinkedHashSet<>();
        for (CommissionPlatformObservation obs : observations) {
            if (conversionId != null && !conversionId.equals(obs.getConversionId())) {
                continue;
            }
            if (dateFrom != null && obs.getMetricDate().isBefore(dateFrom)) {
                continue;
            }
            if (dateTo != null && obs.getMetricDate().isAfter(dateTo)) {
                continue;
            }
            conversions.add(obs.getConversionId());
        }
        int rebuilt = 0;
        int mismatches = 0;
        for (UUID id : conversions) {
            CommissionCurrentState before = stateRepository.findByWorkspaceIdAndConversionId(workspaceId, id).orElse(null);
            CommissionCurrentStatus beforeStatus = before == null ? null : before.getStatus();
            BigDecimal beforeAmount = before == null ? null : before.getAmount();
            CommissionPlatformObservation latest = null;
            for (CommissionPlatformObservation obs : observations) {
                if (obs.getConversionId().equals(id)) {
                    latest = obs;
                }
            }
            refreshProjection(workspaceId, id, latest == null ? null : latest.getConversionTime(), now, true);
            CommissionCurrentState after = stateRepository.findByWorkspaceIdAndConversionId(workspaceId, id).orElse(null);
            rebuilt++;
            if (beforeStatus != (after == null ? null : after.getStatus())
                    || beforeAmount == null || after == null || beforeAmount.compareTo(after.getAmount()) != 0) {
                mismatches++;
            }
        }
        return new RebuildResult(rebuilt, mismatches);
    }

    private static CommissionCurrentStatus mapStatus(CommissionEntryStatus status) {
        return switch (status) {
            case PENDING -> CommissionCurrentStatus.PENDING;
            case APPROVED -> CommissionCurrentStatus.APPROVED;
            case REJECTED -> CommissionCurrentStatus.REJECTED;
            default -> CommissionCurrentStatus.PENDING;
        };
    }

    private static String normalizeCurrency(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!trimmed.matches("^[A-Z]{3}$")) {
            throw new CommissionValidationException(field + " must be an ISO-4217 currency code.");
        }
        return trimmed;
    }

    private static void validateAmount(BigDecimal amount, String field) {
        if (amount == null) {
            return;
        }
        if (amount.signum() < 0) {
            throw new CommissionValidationException(field + " must not be negative.");
        }
        if (amount.scale() > 6) {
            throw new CommissionValidationException(field + " must have at most 6 decimal places.");
        }
    }

    private static String plain(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }
}
