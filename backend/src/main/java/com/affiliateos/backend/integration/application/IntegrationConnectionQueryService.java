package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.integration.domain.ConnectionStatus;
import com.affiliateos.backend.integration.domain.CredentialStatus;
import com.affiliateos.backend.integration.domain.IntegrationConnection;
import com.affiliateos.backend.integration.domain.IntegrationCredential;
import com.affiliateos.backend.integration.domain.IntegrationProvider;
import com.affiliateos.backend.integration.infrastructure.IntegrationConnectionRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationCredentialRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationProviderRepository;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class IntegrationConnectionQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final WorkspaceAuthorizationService authorizationService;
    private final IntegrationConnectionRepository connectionRepository;
    private final IntegrationCredentialRepository credentialRepository;
    private final IntegrationProviderRepository providerRepository;

    public IntegrationConnectionQueryService(
            WorkspaceAuthorizationService authorizationService,
            IntegrationConnectionRepository connectionRepository,
            IntegrationCredentialRepository credentialRepository,
            IntegrationProviderRepository providerRepository
    ) {
        this.authorizationService = authorizationService;
        this.connectionRepository = connectionRepository;
        this.credentialRepository = credentialRepository;
        this.providerRepository = providerRepository;
    }

    @Transactional(readOnly = true)
    public Page<IntegrationConnectionView> listConnections(
            UUID userId,
            UUID workspaceId,
            int page,
            int size,
            String providerCode,
            String kind,
            ConnectionStatus status
    ) {
        validatePaging(page, size);
        authorizationService.requirePermission(
                userId,
                workspaceId,
                IntegrationPermissions.READ
        );

        List<IntegrationProvider> providers = providerRepository.findAll();
        Map<UUID, IntegrationProvider> providersById = new HashMap<>();
        for (IntegrationProvider provider : providers) {
            providersById.put(provider.getId(), provider);
        }

        List<UUID> providerIds = providers.stream()
                .filter(provider -> providerCode == null
                        || providerCode.isBlank()
                        || provider.getCode().equals(providerCode.trim()))
                .filter(provider -> kind == null
                        || kind.isBlank()
                        || provider.getKind().equals(kind.trim()))
                .map(IntegrationProvider::getId)
                .toList();
        if (providerIds.isEmpty()) {
            return Page.empty(PageRequest.of(page, size));
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.asc("id")
                )
        );
        Page<IntegrationConnection> connections = connectionRepository.findAll(
                connectionSpecification(workspaceId, providerIds, status),
                pageable
        );
        Map<UUID, String> credentialStatuses =
                credentialStatuses(workspaceId, connections.getContent());
        return connections.map(connection -> toView(
                connection,
                providersById,
                credentialStatuses
        ));
    }

    @Transactional(readOnly = true)
    public IntegrationConnectionView getConnection(
            UUID userId,
            UUID workspaceId,
            UUID connectionId
    ) {
        authorizationService.requirePermission(
                userId,
                workspaceId,
                IntegrationPermissions.READ
        );
        IntegrationConnection connection = connectionRepository
                .findByIdAndWorkspaceId(connectionId, workspaceId)
                .orElseThrow(IntegrationConnectionNotFoundException::new);
        IntegrationProvider provider = providerRepository
                .findById(connection.getProviderId())
                .orElseThrow(IntegrationConnectionNotFoundException::new);
        return toView(
                connection,
                Map.of(provider.getId(), provider),
                credentialStatuses(workspaceId, List.of(connection))
        );
    }

    private static Specification<IntegrationConnection> connectionSpecification(
            UUID workspaceId,
            List<UUID> providerIds,
            ConnectionStatus status
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            predicates.add(root.get("providerId").in(providerIds));
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private IntegrationConnectionView toView(
            IntegrationConnection connection,
            Map<UUID, IntegrationProvider> providersById,
            Map<UUID, String> credentialStatuses
    ) {
        IntegrationProvider provider = providersById.get(connection.getProviderId());
        return new IntegrationConnectionView(
                connection,
                provider == null ? null : provider.getCode(),
                provider == null ? null : provider.getName(),
                provider == null ? null : provider.getKind(),
                credentialStatuses.getOrDefault(connection.getId(), "MISSING")
        );
    }

    private Map<UUID, String> credentialStatuses(
            UUID workspaceId,
            List<IntegrationConnection> connections
    ) {
        if (connections.isEmpty()) {
            return Map.of();
        }
        List<UUID> connectionIds = connections.stream()
                .map(IntegrationConnection::getId)
                .toList();
        List<IntegrationCredential> credentials = credentialRepository
                .findAllByWorkspaceIdAndConnectionIdIn(workspaceId, connectionIds);
        Map<UUID, Set<CredentialStatus>> statusesByConnection = new HashMap<>();
        for (IntegrationCredential credential : credentials) {
            statusesByConnection
                    .computeIfAbsent(
                            credential.getConnectionId(),
                            key -> EnumSet.noneOf(CredentialStatus.class)
                    )
                    .add(credential.getStatus());
        }
        Map<UUID, String> result = new HashMap<>();
        for (UUID connectionId : connectionIds) {
            Set<CredentialStatus> statuses =
                    statusesByConnection.getOrDefault(connectionId, Set.of());
            String credentialStatus;
            if (statuses.contains(CredentialStatus.ACTIVE)) {
                credentialStatus = "CONFIGURED";
            } else if (statuses.contains(CredentialStatus.EXPIRED)) {
                credentialStatus = "EXPIRED";
            } else {
                credentialStatus = "MISSING";
            }
            result.put(connectionId, credentialStatus);
        }
        return result;
    }

    static void validatePaging(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidIntegrationRequestException(
                    "Page must be non-negative and size must be between 1 and 100."
            );
        }
    }
}
