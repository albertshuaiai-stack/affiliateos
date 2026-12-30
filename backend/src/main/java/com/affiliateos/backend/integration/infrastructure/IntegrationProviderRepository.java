package com.affiliateos.backend.integration.infrastructure;

import com.affiliateos.backend.integration.domain.IntegrationProvider;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IntegrationProviderRepository
        extends JpaRepository<IntegrationProvider, UUID> {

    Optional<IntegrationProvider> findByCode(String code);

    List<IntegrationProvider> findAllByStatusOrderByCodeAsc(String status);

    List<IntegrationProvider> findAllByKindAndStatusOrderByCodeAsc(String kind, String status);
}
