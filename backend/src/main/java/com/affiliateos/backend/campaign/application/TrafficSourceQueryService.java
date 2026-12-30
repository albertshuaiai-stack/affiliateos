package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class TrafficSourceQueryService {

    private final TrafficSourceRepository trafficSourceRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public TrafficSourceQueryService(
            TrafficSourceRepository trafficSourceRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.trafficSourceRepository = trafficSourceRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public List<TrafficSourceView> listTrafficSources(UUID workspaceId, UUID actorUserId) {
        authorizationService.requirePermission(actorUserId, workspaceId, CampaignPermissions.READ);
        return trafficSourceRepository.findAllByOrderByCodeAsc().stream()
                .map(TrafficSourceView::from).toList();
    }
}
