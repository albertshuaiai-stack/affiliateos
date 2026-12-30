package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.ActionPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ActionPolicyRepository extends JpaRepository<ActionPolicy, String> {

    Optional<ActionPolicy> findByActionTypeAndStatus(String actionType, ActionPolicy.Status status);

    List<ActionPolicy> findByStatus(ActionPolicy.Status status);

    List<ActionPolicy> findByStatusAndModule(ActionPolicy.Status status, String module);
}
