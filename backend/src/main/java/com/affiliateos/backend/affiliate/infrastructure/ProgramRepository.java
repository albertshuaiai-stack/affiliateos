package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.Program;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProgramRepository extends JpaRepository<Program, UUID>, JpaSpecificationExecutor<Program> {

    Optional<Program> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Program p WHERE p.id = :id AND p.workspaceId = :workspaceId")
    Optional<Program> findByIdAndWorkspaceIdForUpdate(
            @Param("id") UUID id,
            @Param("workspaceId") UUID workspaceId
    );

    Page<Program> findAllByWorkspaceId(UUID workspaceId, Pageable pageable);

    List<Program> findAllByWorkspaceIdAndNetworkAccountId(UUID workspaceId, UUID networkAccountId);

    boolean existsByWorkspaceIdAndNetworkAccountIdAndExternalProgramId(
            UUID workspaceId,
            UUID networkAccountId,
            String externalProgramId
    );
}
