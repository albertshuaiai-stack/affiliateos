package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.OfferManagementService;
import com.affiliateos.backend.affiliate.application.OfferQueryService;
import com.affiliateos.backend.affiliate.application.OfferView;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/offers")
public class OfferController {

    private final OfferQueryService queryService;
    private final OfferManagementService managementService;

    public OfferController(
            OfferQueryService queryService,
            OfferManagementService managementService
    ) {
        this.queryService = queryService;
        this.managementService = managementService;
    }

    @PostMapping
    public ResponseEntity<OfferResponse> createOffer(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateOfferRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        OfferView view = managementService.createOffer(
                workspaceId,
                actorUserId,
                request.programId(),
                request.name(),
                request.externalOfferId(),
                request.description(),
                request.landingUrl(),
                request.trackingUrl(),
                request.termsUrl(),
                request.countries(),
                request.category(),
                request.currency(),
                request.status()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(OfferResponse.from(view));
    }

    @GetMapping
    public ResponseEntity<OfferPageResponse> listOffers(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID programId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        Page<OfferView> offers = queryService.listOffers(
                workspaceId, actorUserId, page, size, programId, status, includeArchived);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(OfferPageResponse.from(offers));
    }

    @GetMapping("/{offerId}")
    public ResponseEntity<OfferResponse> getOffer(
            @PathVariable UUID workspaceId,
            @PathVariable UUID offerId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(OfferResponse.from(queryService.getOffer(workspaceId, actorUserId, offerId)));
    }

    @PutMapping("/{offerId}")
    public ResponseEntity<OfferResponse> updateOffer(
            @PathVariable UUID workspaceId,
            @PathVariable UUID offerId,
            @Valid @RequestBody UpdateOfferRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        OfferView view = managementService.updateOffer(
                workspaceId,
                actorUserId,
                offerId,
                request.name(),
                request.externalOfferId(),
                request.description(),
                request.landingUrl(),
                request.trackingUrl(),
                request.termsUrl(),
                request.countries(),
                request.category(),
                request.currency(),
                request.status()
        );
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(OfferResponse.from(view));
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
