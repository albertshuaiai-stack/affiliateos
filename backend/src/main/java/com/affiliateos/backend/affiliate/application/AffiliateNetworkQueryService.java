package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;
import com.affiliateos.backend.affiliate.domain.AffiliateNetworkStatus;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AffiliateNetworkQueryService {

    private final AffiliateNetworkRepository networkRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public AffiliateNetworkQueryService(
            AffiliateNetworkRepository networkRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.networkRepository = networkRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public List<AffiliateNetworkView> listNetworks(
            UUID workspaceId,
            UUID actorUserId,
            String status
    ) {
        authorizationService.requirePermission(
                actorUserId,
                workspaceId,
                AffiliatePermissions.READ
        );

        AffiliateNetworkStatus filter = parseStatus(status);
        if (filter == null) {
            return networkRepository.findAll(Sort.by(Sort.Direction.ASC, "code")).stream()
                    .map(AffiliateNetworkView::from)
                    .toList();
        }
        return networkRepository.findAllByStatusOrderByCodeAsc(filter).stream()
                .map(AffiliateNetworkView::from)
                .toList();
    }

    private static AffiliateNetworkStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return AffiliateNetworkStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException("Status filter is invalid.");
        }
    }
}
