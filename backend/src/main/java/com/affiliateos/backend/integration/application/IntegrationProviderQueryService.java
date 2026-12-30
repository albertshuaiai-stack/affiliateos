package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.integration.domain.IntegrationProvider;
import com.affiliateos.backend.integration.infrastructure.IntegrationProviderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class IntegrationProviderQueryService {

    private final IntegrationProviderRepository providerRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public IntegrationProviderQueryService(
            IntegrationProviderRepository providerRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.providerRepository = providerRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public List<IntegrationProvider> listActiveProviders(
            UUID userId,
            UUID workspaceId,
            String kind
    ) {
        authorizationService.requirePermission(
                userId,
                workspaceId,
                IntegrationPermissions.READ
        );
        if (kind == null || kind.isBlank()) {
            return providerRepository.findAllByStatusOrderByCodeAsc("ACTIVE");
        }
        return providerRepository.findAllByKindAndStatusOrderByCodeAsc(
                kind.trim(),
                "ACTIVE"
        );
    }
}
