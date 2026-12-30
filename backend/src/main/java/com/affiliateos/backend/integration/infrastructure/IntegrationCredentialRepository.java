package com.affiliateos.backend.integration.infrastructure;

import com.affiliateos.backend.integration.domain.CredentialStatus;
import com.affiliateos.backend.integration.domain.IntegrationCredential;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IntegrationCredentialRepository
        extends JpaRepository<IntegrationCredential, UUID> {

    Optional<IntegrationCredential>
    findFirstByWorkspaceIdAndConnectionIdAndCredentialKindAndStatusOrderByVersionDesc(
            UUID workspaceId,
            UUID connectionId,
            String credentialKind,
            CredentialStatus status
    );

    boolean existsByWorkspaceIdAndConnectionIdAndCredentialKindAndStatus(
            UUID workspaceId,
            UUID connectionId,
            String credentialKind,
            CredentialStatus status
    );

    boolean existsByWorkspaceIdAndConnectionIdAndStatus(
            UUID workspaceId,
            UUID connectionId,
            CredentialStatus status
    );

    List<IntegrationCredential>
    findAllByWorkspaceIdAndConnectionIdAndCredentialKindOrderByVersionDesc(
            UUID workspaceId,
            UUID connectionId,
            String credentialKind
    );

    List<IntegrationCredential> findAllByWorkspaceIdAndConnectionIdIn(
            UUID workspaceId,
            Collection<UUID> connectionIds
    );
}
