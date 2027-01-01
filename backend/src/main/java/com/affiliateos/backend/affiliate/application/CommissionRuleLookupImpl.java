package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.api.CommissionRuleLookup;
import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleStatus;
import com.affiliateos.backend.affiliate.infrastructure.CommissionRuleRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 4.3 read-only rule lookup for 4.7 estimates: all rules of an offer (no status filter; active flag exposed). */
@Service
public class CommissionRuleLookupImpl implements CommissionRuleLookup {

    private final CommissionRuleRepository ruleRepository;

    public CommissionRuleLookupImpl(CommissionRuleRepository ruleRepository) {
        this.ruleRepository = ruleRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RuleSnapshot> findRules(UUID workspaceId, UUID offerId) {
        List<RuleSnapshot> result = new ArrayList<>();
        for (CommissionRule rule : ruleRepository
                .findAllByWorkspaceIdAndOfferIdOrderByEffectiveFromDesc(workspaceId, offerId)) {
            result.add(new RuleSnapshot(rule.getId(), rule.getRuleType().name(), rule.getRate(), rule.getCurrency(),
                    rule.getEffectiveFrom(), rule.getEffectiveTo(), rule.getVersion(), rule.getSource().name(),
                    rule.getStatus() == CommissionRuleStatus.ACTIVE));
        }
        return result;
    }
}
