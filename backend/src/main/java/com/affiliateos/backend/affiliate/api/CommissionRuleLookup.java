package com.affiliateos.backend.affiliate.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Public read-only 4.3 commission rule contract for 4.7 (design §9.2: 4.3 -> 4.7 rule snapshot). */
public interface CommissionRuleLookup {

    /** ALL rules of the offer (any status/version) ordered by effectiveFrom; historical recalculation must not filter by current status. */
    List<RuleSnapshot> findRules(UUID workspaceId, UUID offerId);

    record RuleSnapshot(UUID id, String ruleType, BigDecimal rate, String currency, LocalDate effectiveFrom,
                        LocalDate effectiveTo, int version, String source, boolean active) {
    }
}
