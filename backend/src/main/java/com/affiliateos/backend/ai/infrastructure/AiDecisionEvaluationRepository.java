package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AiDecisionEvaluation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiDecisionEvaluationRepository extends JpaRepository<AiDecisionEvaluation, UUID> {

    List<AiDecisionEvaluation> findByDecisionIdOrderByEvaluatedAtDesc(UUID decisionId);

    Page<AiDecisionEvaluation> findByDecisionIdAndWorkspaceIdOrderByEvaluatedAtDesc(
            UUID decisionId, UUID workspaceId, Pageable pageable);
}
