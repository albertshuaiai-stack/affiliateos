package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleStatus;
import com.affiliateos.backend.affiliate.domain.CommissionRuleTier;
import com.affiliateos.backend.affiliate.infrastructure.CommissionRuleRepository;
import com.affiliateos.backend.affiliate.infrastructure.CommissionRuleTierRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CommissionRuleQueryService {

    private final CommissionRuleRepository ruleRepository;
    private final CommissionRuleTierRepository tierRepository;
    private final OfferRepository offerRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public CommissionRuleQueryService(
            CommissionRuleRepository ruleRepository,
            CommissionRuleTierRepository tierRepository,
            OfferRepository offerRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.ruleRepository = ruleRepository;
        this.tierRepository = tierRepository;
        this.offerRepository = offerRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<CommissionRuleView> listRules(
            UUID workspaceId,
            UUID actorUserId,
            UUID offerId,
            int page,
            int size,
            boolean includeArchived
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AffiliatePermissions.READ);
        NetworkAccountQueryService.validatePagination(page, size);
        if (includeArchived
                && !authorizationService.hasPermission(actorUserId, workspaceId, AffiliatePermissions.MANAGE)) {
            throw new WorkspaceAccessDeniedException();
        }
        offerRepository.findByIdAndWorkspaceId(offerId, workspaceId)
                .orElseThrow(OfferNotFoundException::new);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("effectiveFrom"),
                        Sort.Order.desc("createdAt"),
                        Sort.Order.asc("id")
                )
        );
        Page<CommissionRule> rules = includeArchived
                ? ruleRepository.findAllByWorkspaceIdAndOfferId(workspaceId, offerId, pageable)
                : ruleRepository.findAllByWorkspaceIdAndOfferIdAndStatus(
                        workspaceId, offerId, CommissionRuleStatus.ACTIVE, pageable);

        List<UUID> ruleIds = rules.getContent().stream().map(CommissionRule::getId).toList();
        Map<UUID, List<CommissionRuleTier>> tiersByRule = tiersByRule(workspaceId, ruleIds);

        return rules.map(rule -> CommissionRuleView.from(
                rule,
                tiersByRule.getOrDefault(rule.getId(), List.of())
        ));
    }

    @Transactional(readOnly = true)
    public CommissionRuleView getRule(UUID workspaceId, UUID actorUserId, UUID ruleId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AffiliatePermissions.READ);
        CommissionRule rule = ruleRepository.findByIdAndWorkspaceId(ruleId, workspaceId)
                .orElseThrow(CommissionRuleNotFoundException::new);
        List<CommissionRuleTier> tiers =
                tierRepository.findAllByWorkspaceIdAndRuleIdOrderByTierOrderAsc(workspaceId, ruleId);
        return CommissionRuleView.from(rule, tiers);
    }

    private Map<UUID, List<CommissionRuleTier>> tiersByRule(UUID workspaceId, List<UUID> ruleIds) {
        if (ruleIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<CommissionRuleTier>> grouped = new HashMap<>();
        for (CommissionRuleTier tier
                : tierRepository.findAllByWorkspaceIdAndRuleIdInOrderByRuleIdAscTierOrderAsc(workspaceId, ruleIds)) {
            grouped.computeIfAbsent(tier.getRuleId(), key -> new ArrayList<>()).add(tier);
        }
        return grouped;
    }
}
