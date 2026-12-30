package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.CommissionRuleTier;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CommissionRuleTierRepository extends JpaRepository<CommissionRuleTier, UUID> {

    List<CommissionRuleTier> findAllByRuleIdOrderByTierOrderAsc(UUID ruleId);

    List<CommissionRuleTier> findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(
            UUID workspaceId,
            UUID ruleId
    );

    void deleteAllByWorkspaceIdAndRuleId(UUID workspaceId, UUID ruleId);
}
