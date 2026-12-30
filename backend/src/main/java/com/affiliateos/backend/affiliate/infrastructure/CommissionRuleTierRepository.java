package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.CommissionRuleTier;
import org.springframework.data.repository.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Scoped-only repository for commission rule tiers (P2-D). All reads/deletes
 * require the owning workspace so a tier can never be reached by rule id alone.
 */
public interface CommissionRuleTierRepository extends Repository<CommissionRuleTier, UUID> {

    List<CommissionRuleTier> findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(
            UUID workspaceId,
            UUID ruleId
    );

    List<CommissionRuleTier> findAllByWorkspaceIdAndRuleIdInOrderByRuleIdAscTierOrderAsc(
            UUID workspaceId,
            Collection<UUID> ruleIds
    );

    void deleteAllByWorkspaceIdAndRuleId(UUID workspaceId, UUID ruleId);

    CommissionRuleTier save(CommissionRuleTier tier);

    CommissionRuleTier saveAndFlush(CommissionRuleTier tier);

    void flush();
}
