package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.CommissionRuleView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CommissionRuleResponse(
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
        List<CommissionRuleTierResponse> tiers,
        Instant createdAt,
        Instant updatedAt
) {
    public static CommissionRuleResponse from(CommissionRuleView view) {
        return new CommissionRuleResponse(
                view.id(),
                view.offerId(),
                view.ruleType(),
                view.rate(),
                view.currency(),
                view.effectiveFrom(),
                view.effectiveTo(),
                view.status(),
                view.version(),
                view.source(),
                view.externalRuleId(),
                view.tiers().stream().map(CommissionRuleTierResponse::from).toList(),
                view.createdAt(),
                view.updatedAt()
        );
    }
}
