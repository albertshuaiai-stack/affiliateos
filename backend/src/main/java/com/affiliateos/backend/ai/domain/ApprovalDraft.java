package com.affiliateos.backend.ai.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Creation data for a global approval form (P0-05 §3.2). All values are
 * server-derived: models never supply any of these fields.
 */
public record ApprovalDraft(
        UUID workspaceId,
        UUID decisionId,
        String actionRequestId,
        String actionType,
        String toolCode,
        OperationClass operationClass,
        UUID actorUserId,
        UUID requestedBy,
        String targetResourceType,
        UUID targetResourceId,
        Map<String, Object> targetScope,
        Map<String, Object> targetBaseline,
        Map<String, Object> payload,
        String payloadDigest,
        String payloadSchemaVersion,
        BigDecimal budgetImpactAmount,
        String budgetImpactCurrency,
        String budgetImpactPeriod,
        String policyVersion,
        RiskLevel riskLevel,
        Instant expiresAt,
        Map<String, Object> approvalPreview,
        UUID stepId
) {
}
