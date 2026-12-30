package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.ProgramManagementService;
import com.affiliateos.backend.affiliate.application.ProgramQueryService;
import com.affiliateos.backend.affiliate.application.ProgramView;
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
@RequestMapping("/api/v1/workspaces/{workspaceId}/programs")
public class ProgramController {

    private final ProgramQueryService queryService;
    private final ProgramManagementService managementService;

    public ProgramController(
            ProgramQueryService queryService,
            ProgramManagementService managementService
    ) {
        this.queryService = queryService;
        this.managementService = managementService;
    }

    @PostMapping
    public ResponseEntity<ProgramResponse> createProgram(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateProgramRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        ProgramView view = managementService.createProgram(
                workspaceId,
                actorUserId,
                request.networkAccountId(),
                request.name(),
                request.externalProgramId(),
                request.advertiserName(),
                request.programUrl(),
                request.status()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(ProgramResponse.from(view));
    }

    @GetMapping
    public ResponseEntity<ProgramPageResponse> listPrograms(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID networkAccountId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        Page<ProgramView> programs = queryService.listPrograms(
                workspaceId, actorUserId, page, size, networkAccountId, status, includeArchived);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(ProgramPageResponse.from(programs));
    }

    @GetMapping("/{programId}")
    public ResponseEntity<ProgramResponse> getProgram(
            @PathVariable UUID workspaceId,
            @PathVariable UUID programId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(ProgramResponse.from(queryService.getProgram(workspaceId, actorUserId, programId)));
    }

    @PutMapping("/{programId}")
    public ResponseEntity<ProgramResponse> updateProgram(
            @PathVariable UUID workspaceId,
            @PathVariable UUID programId,
            @Valid @RequestBody UpdateProgramRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        ProgramView view = managementService.updateProgram(
                workspaceId,
                actorUserId,
                programId,
                request.name(),
                request.advertiserName(),
                request.programUrl(),
                request.status()
        );
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(ProgramResponse.from(view));
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
