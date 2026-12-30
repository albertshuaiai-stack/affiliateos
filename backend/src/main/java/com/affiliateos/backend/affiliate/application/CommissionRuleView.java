package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleTier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CommissionRuleView(
        UUID id,
        UUID offerId,
        String ruleType,
        BigDecimal rate,
        String currency,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        String status,
        int version,
        String source,
        String externalRuleId,
        List<TierView> tiers,
        Instant createdAt,
        Instant updatedAt
) {
    public record TierView(
            int tierOrder,
            BigDecimal fromAmount,
            BigDecimal toAmount,
            BigDecimal rate
    ) {
    }

    public static CommissionRuleView from(CommissionRule rule, List<CommissionRuleTier> tiers) {
        return new CommissionRuleView(
                rule.getId(),
                rule.getOfferId(),
                rule.getRuleType().name(),
                normalize(rule.getRate()),
                rule.getCurrency(),
                rule.getEffectiveFrom(),
                rule.getEffectiveTo(),
                rule.getStatus().name(),
                rule.getVersion(),
                rule.getSource().name(),
                rule.getExternalRuleId(),
                tiers.stream()
                        .map(tier -> new TierView(
                                tier.getTierOrder(),
                                normalize(tier.getFromAmount()),
                                normalize(tier.getToAmount()),
                                normalize(tier.getRate())))
                        .toList(),
                rule.getCreatedAt(),
                rule.getUpdatedAt()
        );
    }

    private static BigDecimal normalize(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
