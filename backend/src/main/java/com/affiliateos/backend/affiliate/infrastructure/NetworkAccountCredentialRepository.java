package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.NetworkAccountCredential;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface NetworkAccountCredentialRepository
        extends JpaRepository<NetworkAccountCredential, UUID> {

    Optional<NetworkAccountCredential> findByAccountId(UUID accountId);

    boolean existsByAccountId(UUID accountId);
}
