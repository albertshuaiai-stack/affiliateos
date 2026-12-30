package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.OfferStatus;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class OfferQueryService {

    private final OfferRepository offerRepository;
    private final ProgramRepository programRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public OfferQueryService(
            OfferRepository offerRepository,
            ProgramRepository programRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.offerRepository = offerRepository;
        this.programRepository = programRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<OfferView> listOffers(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            UUID programId,
            String status,
            boolean includeArchived
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AffiliatePermissions.READ);
        NetworkAccountQueryService.validatePagination(page, size);
        if (includeArchived
                && !authorizationService.hasPermission(actorUserId, workspaceId, AffiliatePermissions.MANAGE)) {
            throw new WorkspaceAccessDeniedException();
        }
        OfferStatus filter = parseStatus(status);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))
        );
        Specification<Offer> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (programId != null) {
                predicates.add(cb.equal(root.get("programId"), programId));
            }
            if (filter != null) {
                predicates.add(cb.equal(root.get("status"), filter));
            }
            if (!includeArchived) {
                predicates.add(cb.notEqual(root.get("status"), OfferStatus.ARCHIVED));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Offer> offers = offerRepository.findAll(specification, pageable);
        Map<UUID, UUID> accountByProgram = accountByProgram(offers.getContent().stream()
                .map(Offer::getProgramId).collect(Collectors.toSet()));

        return offers.map(offer -> OfferView.from(offer, accountByProgram.get(offer.getProgramId())));
    }

    @Transactional(readOnly = true)
    public OfferView getOffer(UUID workspaceId, UUID actorUserId, UUID offerId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AffiliatePermissions.READ);
        Offer offer = offerRepository.findByIdAndWorkspaceId(offerId, workspaceId)
                .orElseThrow(OfferNotFoundException::new);
        UUID networkAccountId = programRepository.findById(offer.getProgramId())
                .map(Program::getNetworkAccountId)
                .orElse(null);
        return OfferView.from(offer, networkAccountId);
    }

    private Map<UUID, UUID> accountByProgram(Set<UUID> programIds) {
        if (programIds.isEmpty()) {
            return Map.of();
        }
        return programRepository.findAllById(programIds).stream()
                .collect(Collectors.toMap(Program::getId, Program::getNetworkAccountId));
    }

    static OfferStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return OfferStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException("Status filter is invalid.");
        }
    }
}
