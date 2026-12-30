package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AiDecisionEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiDecisionEventRepository extends JpaRepository<AiDecisionEvent, UUID> {

    List<AiDecisionEvent> findByDecisionIdOrderByCreatedAtAsc(UUID decisionId);

    Page<AiDecisionEvent> findByDecisionIdAndWorkspaceIdOrderByCreatedAtAsc(
            UUID decisionId, UUID workspaceId, Pageable pageable);
}
