package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleStatus;
import com.affiliateos.backend.affiliate.domain.CommissionRuleTier;
import com.affiliateos.backend.affiliate.domain.CommissionRuleType;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.OfferStatus;
import com.affiliateos.backend.affiliate.infrastructure.CommissionRuleRepository;
import com.affiliateos.backend.affiliate.infrastructure.CommissionRuleTierRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class CommissionRuleManagementService {

    private static final String RESOURCE_TYPE = "COMMISSION_RULE";
    private static final String ACTION_CREATED = "AFFILIATE_COMMISSION_RULE_CREATED";
    private static final String ACTION_UPDATED = "AFFILIATE_COMMISSION_RULE_UPDATED";
    private static final String ACTION_ARCHIVED = "AFFILIATE_COMMISSION_RULE_ARCHIVED";
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final BigDecimal MAX_FIXED_RATE = new BigDecimal("999.999999");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000");
    private static final int MAX_TIERS = 20;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final CommissionRuleRepository ruleRepository;
    private final CommissionRuleTierRepository tierRepository;
    private final OfferRepository offerRepository;

    public CommissionRuleManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            CommissionRuleRepository ruleRepository,
            CommissionRuleTierRepository tierRepository,
            OfferRepository offerRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.ruleRepository = ruleRepository;
        this.tierRepository = tierRepository;
        this.offerRepository = offerRepository;
    }

    @Transactional
    public CommissionRuleView createRule(
            UUID workspaceId,
            UUID actorUserId,
            UUID offerId,
            CommissionRuleCommand command
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AffiliatePermissions.MANAGE);

        ValidatedRule validated = validateCommand(command);
        Offer offer = offerRepository.findByIdAndWorkspaceIdForUpdate(offerId, workspaceId)
                .orElseThrow(OfferNotFoundException::new);
        if (offer.getStatus() == OfferStatus.ARCHIVED) {
            throw new InvalidAffiliateStateException();
        }
        assertNoOverlap(workspaceId, offerId, validated.effectiveFrom(), validated.effectiveTo(), null);

        CommissionRule rule;
        try {
            rule = CommissionRule.create(
                    workspaceId,
                    offerId,
                    validated.ruleType(),
                    validated.rate(),
                    validated.currency(),
                    validated.effectiveFrom(),
                    validated.effectiveTo(),
                    null,
                    null,
                    null,
                    actorUserId
            );
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException(exception.getMessage());
        }
        ruleRepository.saveAndFlush(rule);
        List<CommissionRuleTier> tiers = saveTiers(workspaceId, rule.getId(), validated.tiers());
        audit(actorUserId, workspaceId, ACTION_CREATED, rule);
        return CommissionRuleView.from(rule, tiers);
    }

    @Transactional
    public CommissionRuleView updateRule(
            UUID workspaceId,
            UUID actorUserId,
            UUID ruleId,
            CommissionRuleCommand command
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AffiliatePermissions.MANAGE);

        ValidatedRule validated = validateCommand(command);
        CommissionRule rule = ruleRepository.findByIdAndWorkspaceIdForUpdate(ruleId, workspaceId)
                .orElseThrow(CommissionRuleNotFoundException::new);
        if (rule.getStatus() == CommissionRuleStatus.ARCHIVED) {
            throw new InvalidAffiliateStateException();
        }
        assertNoOverlap(workspaceId, rule.getOfferId(),
                validated.effectiveFrom(), validated.effectiveTo(), ruleId);

        try {
            rule.updateDefinition(
                    validated.ruleType(),
                    validated.rate(),
                    validated.currency(),
                    validated.effectiveFrom(),
                    validated.effectiveTo(),
                    rule.getExternalRuleId(),
                    rule.getPlatformPayload(),
                    rule.getPlatformSchemaVersion()
            );
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException(exception.getMessage());
        }
        ruleRepository.saveAndFlush(rule);

        tierRepository.deleteAllByWorkspaceIdAndRuleId(workspaceId, ruleId);
        tierRepository.flush();
        List<CommissionRuleTier> tiers = saveTiers(workspaceId, ruleId, validated.tiers());

        audit(actorUserId, workspaceId, ACTION_UPDATED, rule);
        return CommissionRuleView.from(rule, tiers);
    }

    @Transactional
    public void archiveRule(UUID workspaceId, UUID actorUserId, UUID ruleId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AffiliatePermissions.MANAGE);

        CommissionRule rule = ruleRepository.findByIdAndWorkspaceIdForUpdate(ruleId, workspaceId)
                .orElseThrow(CommissionRuleNotFoundException::new);
        if (rule.getStatus() == CommissionRuleStatus.ARCHIVED) {
            throw new InvalidAffiliateStateException();
        }
        try {
            rule.archive();
        } catch (IllegalStateException exception) {
            throw new InvalidAffiliateStateException();
        }
        ruleRepository.saveAndFlush(rule);
        audit(actorUserId, workspaceId, ACTION_ARCHIVED, rule);
    }

    private List<CommissionRuleTier> saveTiers(
            UUID workspaceId,
            UUID ruleId,
            List<ValidatedTier> tiers
    ) {
        if (tiers.isEmpty()) {
            return List.of();
        }
        List<CommissionRuleTier> saved = new ArrayList<>();
        for (ValidatedTier tier : tiers) {
            CommissionRuleTier entity = CommissionRuleTier.create(
                    workspaceId,
                    ruleId,
                    tier.tierOrder(),
                    tier.fromAmount(),
                    tier.toAmount(),
                    tier.rate()
            );
            saved.add(tierRepository.save(entity));
        }
        tierRepository.flush();
        return saved;
    }

    private void assertNoOverlap(
            UUID workspaceId,
            UUID offerId,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            UUID excludeRuleId
    ) {
        List<CommissionRule> activeRules = ruleRepository
                .findAllByWorkspaceIdAndOfferIdAndStatusOrderByEffectiveFromAsc(
                        workspaceId, offerId, CommissionRuleStatus.ACTIVE);
        for (CommissionRule existing : activeRules) {
            if (excludeRuleId != null && excludeRuleId.equals(existing.getId())) {
                continue;
            }
            LocalDate existingFrom = existing.getEffectiveFrom();
            LocalDate existingTo = existing.getEffectiveTo();
            boolean startsBeforeOrOnNewEnd = effectiveTo == null || !existingFrom.isAfter(effectiveTo);
            boolean endsAfterOrOnNewStart = existingTo == null || !effectiveFrom.isAfter(existingTo);
            if (startsBeforeOrOnNewEnd && endsAfterOrOnNewStart) {
                throw new CommissionRuleOverlapException();
            }
        }
    }

    private void audit(UUID actorUserId, UUID workspaceId, String action, CommissionRule rule) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("offerId", rule.getOfferId().toString());
        metadata.put("ruleType", rule.getRuleType().name());
        metadata.put("currency", rule.getCurrency());
        metadata.put("effectiveFrom", rule.getEffectiveFrom().toString());
        if (rule.getEffectiveTo() != null) {
            metadata.put("effectiveTo", rule.getEffectiveTo().toString());
        }
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                action,
                RESOURCE_TYPE,
                rule.getId().toString(),
                metadata
        );
    }

    private ValidatedRule validateCommand(CommissionRuleCommand command) {
        if (command == null) {
            throw validation("Request body is required.");
        }
        CommissionRuleType ruleType = parseRuleType(command.ruleType());
        BigDecimal rate = command.rate();
        if (rate != null && rate.scale() > 6) {
            throw validation("Rate must have at most 6 decimal places.");
        }
        if (ruleType == CommissionRuleType.PERCENTAGE) {
            if (rate == null || rate.signum() <= 0 || rate.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw validation("PERCENTAGE rate must be greater than 0 and at most 100.");
            }
        } else if (ruleType == CommissionRuleType.FIXED_AMOUNT) {
            if (rate == null || rate.signum() <= 0) {
                throw validation("FIXED_AMOUNT rate must be greater than 0.");
            }
            if (rate.compareTo(MAX_FIXED_RATE) > 0) {
                throw validation("FIXED_AMOUNT rate must not exceed 999.999999.");
            }
        } else if (rate != null) {
            throw validation("TIERED_PERCENTAGE rules must not define a rate.");
        }

        String currency = normalizeCurrency(command.currency());
        LocalDate from = parseDate(command.effectiveFrom(), "effectiveFrom", true);
        LocalDate to = parseDate(command.effectiveTo(), "effectiveTo", false);
        if (to != null && to.isBefore(from)) {
            throw validation("effectiveTo must not be before effectiveFrom.");
        }
        List<ValidatedTier> tiers = validateTiers(ruleType, command.tiers());
        return new ValidatedRule(ruleType, rate, currency, from, to, tiers);
    }

    private String normalizeCurrency(String rawCurrency) {
        if (rawCurrency == null || rawCurrency.isBlank()) {
            throw validation("Currency is required.");
        }
        String normalized = rawCurrency.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(normalized).matches()) {
            throw validation("Currency must be an ISO-4217 code.");
        }
        return normalized;
    }

    private LocalDate parseDate(String rawValue, String field, boolean required) {
        if (rawValue == null || rawValue.isBlank()) {
            if (required) {
                throw validation(field + " is required.");
            }
            return null;
        }
        try {
            return LocalDate.parse(rawValue.trim());
        } catch (DateTimeParseException exception) {
            throw validation(field + " must be a valid ISO date (yyyy-MM-dd).");
        }
    }

    private List<ValidatedTier> validateTiers(
            CommissionRuleType ruleType,
            List<CommissionRuleCommand.TierInput> inputs
    ) {
        if (ruleType != CommissionRuleType.TIERED_PERCENTAGE) {
            if (inputs != null && !inputs.isEmpty()) {
                throw validation("Only TIERED_PERCENTAGE rules may define tiers.");
            }
            return List.of();
        }
        if (inputs == null || inputs.isEmpty()) {
            throw validation("TIERED_PERCENTAGE rules require at least one tier.");
        }
        if (inputs.size() > MAX_TIERS) {
            throw validation("A commission rule may define at most 20 tiers.");
        }

        List<ValidatedTier> result = new ArrayList<>();
        BigDecimal previousTo = null;
        for (int index = 0; index < inputs.size(); index++) {
            CommissionRuleCommand.TierInput tier = inputs.get(index);
            if (tier == null) {
                throw validation("Tier entries must not be null.");
            }
            if (tier.tierOrder() != null && tier.tierOrder() != index) {
                throw validation("Tier orders must be contiguous starting at 0.");
            }
            BigDecimal fromAmount = tier.fromAmount();
            BigDecimal toAmount = tier.toAmount();
            requireAmount(fromAmount, "Tier fromAmount", true);
            if (toAmount != null) {
                requireAmount(toAmount, "Tier toAmount", false);
                if (toAmount.compareTo(fromAmount) <= 0) {
                    throw validation("Tier toAmount must be greater than fromAmount.");
                }
            } else if (index < inputs.size() - 1) {
                throw validation("Only the last tier may omit toAmount.");
            }
            if (index > 0 && fromAmount.compareTo(previousTo) != 0) {
                throw validation("Tier ranges must be contiguous and must not overlap.");
            }
            BigDecimal tierRate = tier.rate();
            if (tierRate == null || tierRate.scale() > 6
                    || tierRate.signum() <= 0 || tierRate.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw validation("Tier rate must be greater than 0 and at most 100.");
            }
            result.add(new ValidatedTier(index, fromAmount, toAmount, tierRate));
            previousTo = toAmount;
        }
        return result;
    }

    private void requireAmount(BigDecimal value, String field, boolean allowZero) {
        if (value == null) {
            throw validation(field + " is required.");
        }
        if (value.scale() > 6) {
            throw validation(field + " must have at most 6 decimal places.");
        }
        if (value.signum() < 0 || (!allowZero && value.signum() == 0)) {
            throw validation(field + " must be greater than 0.");
        }
        if (value.compareTo(MAX_AMOUNT) >= 0) {
            throw validation(field + " exceeds the maximum supported amount.");
        }
    }

    private static CommissionRuleType parseRuleType(String rawRuleType) {
        if (rawRuleType == null || rawRuleType.isBlank()) {
            throw validation("ruleType is required.");
        }
        try {
            return CommissionRuleType.valueOf(rawRuleType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw validation("ruleType must be PERCENTAGE, FIXED_AMOUNT or TIERED_PERCENTAGE.");
        }
    }

    private static AffiliateValidationException validation(String message) {
        return new AffiliateValidationException(message);
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }

    private record ValidatedRule(
            CommissionRuleType ruleType,
            BigDecimal rate,
            String currency,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            List<ValidatedTier> tiers
    ) {
    }

    private record ValidatedTier(
            int tierOrder,
            BigDecimal fromAmount,
            BigDecimal toAmount,
            BigDecimal rate
    ) {
    }
}
