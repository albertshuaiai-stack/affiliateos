package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountStatus;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.OfferStatus;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.domain.ProgramStatus;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class OfferManagementService {

    private static final String RESOURCE_TYPE = "OFFER";
    private static final String ACTION_CREATED = "AFFILIATE_OFFER_CREATED";
    private static final String ACTION_UPDATED = "AFFILIATE_OFFER_UPDATED";

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final OfferRepository offerRepository;
    private final ProgramRepository programRepository;
    private final NetworkAccountRepository accountRepository;

    public OfferManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            OfferRepository offerRepository,
            ProgramRepository programRepository,
            NetworkAccountRepository accountRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.offerRepository = offerRepository;
        this.programRepository = programRepository;
        this.accountRepository = accountRepository;
    }

    @Transactional
    public OfferView createOffer(
            UUID workspaceId,
            UUID actorUserId,
            UUID programId,
            String name,
            String externalOfferId,
            String description,
            String landingUrl,
            String trackingUrl,
            String termsUrl,
            List<String> countries,
            String category,
            String currency,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AffiliatePermissions.MANAGE);

        OfferStatus requestedStatus = parseRequestedStatus(status);
        if (requestedStatus != null && requestedStatus != OfferStatus.ACTIVE) {
            throw new InvalidAffiliateStateException();
        }

        Program program = programRepository.findByIdAndWorkspaceIdForUpdate(programId, workspaceId)
                .orElseThrow(ProgramNotFoundException::new);
        if (program.getStatus() == ProgramStatus.ARCHIVED) {
            throw new InvalidAffiliateStateException();
        }

        NetworkAccount account = accountRepository
                .findByIdAndWorkspaceId(program.getNetworkAccountId(), workspaceId)
                .orElseThrow(NetworkAccountNotFoundException::new);
        if (account.getStatus() != NetworkAccountStatus.ACTIVE) {
            throw new InvalidAffiliateStateException();
        }

        Offer offer;
        try {
            offer = Offer.create(
                    workspaceId,
                    programId,
                    externalOfferId,
                    name,
                    description,
                    landingUrl,
                    trackingUrl,
                    termsUrl,
                    countries,
                    category,
                    currency,
                    null,
                    null,
                    actorUserId
            );
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException(exception.getMessage());
        }
        offerRepository.saveAndFlush(offer);

        Map<String, Object> metadata = new LinkedHashMap<>();
        if (offer.getExternalOfferId() != null) {
            metadata.put("externalOfferId", offer.getExternalOfferId());
        }
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_CREATED,
                RESOURCE_TYPE,
                offer.getId().toString(),
                metadata
        );

        return OfferView.from(offer, program.getNetworkAccountId());
    }

    @Transactional
    public OfferView updateOffer(
            UUID workspaceId,
            UUID actorUserId,
            UUID offerId,
            String name,
            String externalOfferId,
            String description,
            String landingUrl,
            String trackingUrl,
            String termsUrl,
            List<String> countries,
            String category,
            String currency,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AffiliatePermissions.MANAGE);

        Offer offer = offerRepository.findByIdAndWorkspaceIdForUpdate(offerId, workspaceId)
                .orElseThrow(OfferNotFoundException::new);

        List<String> changes = new ArrayList<>();

        if (externalOfferId != null) {
            String before = offer.getExternalOfferId();
            try {
                offer.changeExternalOfferId(externalOfferId);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getExternalOfferId(), before)) {
                changes.add("external_offer_id");
            }
        }
        if (name != null) {
            String before = offer.getName();
            try {
                offer.changeName(name);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getName(), before)) {
                changes.add("name");
            }
        }
        if (description != null) {
            String before = offer.getDescription();
            try {
                offer.changeDescription(description);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getDescription(), before)) {
                changes.add("description");
            }
        }
        if (landingUrl != null) {
            String before = offer.getLandingUrl();
            try {
                offer.changeLandingUrl(landingUrl);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getLandingUrl(), before)) {
                changes.add("landing_url");
            }
        }
        if (trackingUrl != null) {
            String before = offer.getTrackingUrl();
            try {
                offer.changeTrackingUrl(trackingUrl);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getTrackingUrl(), before)) {
                changes.add("tracking_url");
            }
        }
        if (termsUrl != null) {
            String before = offer.getTermsUrl();
            try {
                offer.changeTermsUrl(termsUrl);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getTermsUrl(), before)) {
                changes.add("terms_url");
            }
        }
        if (countries != null) {
            List<String> before = offer.getCountries();
            try {
                offer.changeCountries(countries);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getCountries(), before)) {
                changes.add("countries");
            }
        }
        if (category != null) {
            String before = offer.getCategory();
            try {
                offer.changeCategory(category);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getCategory(), before)) {
                changes.add("category");
            }
        }
        if (currency != null) {
            String before = offer.getCurrency();
            try {
                offer.changeCurrency(currency);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(offer.getCurrency(), before)) {
                changes.add("currency");
            }
        }
        if (status != null) {
            OfferStatus nextStatus = parseRequestedStatus(status);
            if (nextStatus != offer.getStatus()) {
                try {
                    offer.changeStatus(nextStatus);
                } catch (IllegalStateException exception) {
                    throw new InvalidAffiliateStateException();
                }
                changes.add("status");
            }
        }

        UUID networkAccountId = programRepository.findById(offer.getProgramId())
                .map(Program::getNetworkAccountId)
                .orElse(null);

        if (changes.isEmpty()) {
            return OfferView.from(offer, networkAccountId);
        }

        offerRepository.saveAndFlush(offer);
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_UPDATED,
                RESOURCE_TYPE,
                offerId.toString(),
                Map.of("changes", changes)
        );
        return OfferView.from(offer, networkAccountId);
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }

    private static OfferStatus parseRequestedStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return OfferStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException("Status is invalid.");
        }
    }
}
