package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.PromptVersion;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PromptVersionRepository extends JpaRepository<PromptVersion, UUID>, JpaSpecificationExecutor<PromptVersion> {

    Optional<PromptVersion> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    /** System built-in prompts (workspace_id IS NULL). */
    Optional<PromptVersion> findFirstByCodeAndWorkspaceIdIsNullOrderByVersionDesc(String code);

    Optional<PromptVersion> findFirstByWorkspaceIdAndCodeOrderByVersionDesc(UUID workspaceId, String code);

    Page<PromptVersion> findByWorkspaceId(UUID workspaceId, Pageable pageable);

    Page<PromptVersion> findByCode(String code, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PromptVersion p where p.id = :id and p.workspaceId = :workspaceId")
    Optional<PromptVersion> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);
}
