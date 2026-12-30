package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountStatus;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.domain.ProgramStatus;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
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
public class ProgramManagementService {

    private static final String RESOURCE_TYPE = "PROGRAM";
    private static final String ACTION_CREATED = "AFFILIATE_PROGRAM_CREATED";
    private static final String ACTION_UPDATED = "AFFILIATE_PROGRAM_UPDATED";

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final ProgramRepository programRepository;
    private final NetworkAccountRepository accountRepository;
    private final AffiliateNetworkRepository networkRepository;

    public ProgramManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            ProgramRepository programRepository,
            NetworkAccountRepository accountRepository,
            AffiliateNetworkRepository networkRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.programRepository = programRepository;
        this.accountRepository = accountRepository;
        this.networkRepository = networkRepository;
    }

    @Transactional
    public ProgramView createProgram(
            UUID workspaceId,
            UUID actorUserId,
            UUID networkAccountId,
            String name,
            String externalProgramId,
            String advertiserName,
            String programUrl,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AffiliatePermissions.MANAGE);

        ProgramStatus requestedStatus = parseRequestedStatus(status);
        if (requestedStatus != null && requestedStatus != ProgramStatus.ACTIVE) {
            throw new InvalidAffiliateStateException();
        }

        NetworkAccount account = accountRepository
                .findByIdAndWorkspaceIdForUpdate(networkAccountId, workspaceId)
                .orElseThrow(NetworkAccountNotFoundException::new);
        if (account.getStatus() != NetworkAccountStatus.ACTIVE) {
            throw new InvalidAffiliateStateException();
        }

        Program program;
        try {
            program = Program.create(
                    workspaceId,
                    networkAccountId,
                    externalProgramId,
                    name,
                    advertiserName,
                    programUrl,
                    null,
                    null,
                    actorUserId
            );
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException(exception.getMessage());
        }
        programRepository.saveAndFlush(program);

        Map<String, Object> metadata = new LinkedHashMap<>();
        if (program.getExternalProgramId() != null) {
            metadata.put("externalProgramId", program.getExternalProgramId());
        }
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_CREATED,
                RESOURCE_TYPE,
                program.getId().toString(),
                metadata
        );

        return ProgramView.from(program, networkCodeOf(account.getNetworkId()));
    }

    @Transactional
    public ProgramView updateProgram(
            UUID workspaceId,
            UUID actorUserId,
            UUID programId,
            String name,
            String advertiserName,
            String programUrl,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AffiliatePermissions.MANAGE);

        Program program = programRepository.findByIdAndWorkspaceIdForUpdate(programId, workspaceId)
                .orElseThrow(ProgramNotFoundException::new);

        List<String> changes = new ArrayList<>();

        if (name != null || advertiserName != null || programUrl != null) {
            String beforeName = program.getName();
            String beforeAdvertiser = program.getAdvertiserName();
            String beforeUrl = program.getProgramUrl();
            String desiredName = name != null ? name : beforeName;
            String desiredAdvertiser = advertiserName != null ? advertiserName : beforeAdvertiser;
            String desiredUrl = programUrl != null ? programUrl : beforeUrl;
            try {
                program.updateDetails(desiredName, desiredAdvertiser, desiredUrl);
            } catch (IllegalArgumentException exception) {
                throw new AffiliateValidationException(exception.getMessage());
            }
            if (!Objects.equals(program.getName(), beforeName)) {
                changes.add("name");
            }
            if (!Objects.equals(program.getAdvertiserName(), beforeAdvertiser)) {
                changes.add("advertiser_name");
            }
            if (!Objects.equals(program.getProgramUrl(), beforeUrl)) {
                changes.add("program_url");
            }
        }

        if (status != null) {
            ProgramStatus nextStatus = parseRequestedStatus(status);
            if (nextStatus != program.getStatus()) {
                try {
                    program.changeStatus(nextStatus);
                } catch (IllegalStateException exception) {
                    throw new InvalidAffiliateStateException();
                }
                changes.add("status");
            }
        }

        NetworkAccount account = accountRepository.findById(program.getNetworkAccountId()).orElse(null);
        String networkCode = account == null ? "" : networkCodeOf(account.getNetworkId());

        if (changes.isEmpty()) {
            return ProgramView.from(program, networkCode);
        }

        programRepository.saveAndFlush(program);
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_UPDATED,
                RESOURCE_TYPE,
                programId.toString(),
                Map.of("changes", changes)
        );
        return ProgramView.from(program, networkCode);
    }

    private String networkCodeOf(UUID networkId) {
        return networkRepository.findById(networkId).map(AffiliateNetwork::getCode).orElse("");
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }

    private static ProgramStatus parseRequestedStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return ProgramStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException("Status is invalid.");
        }
    }
}
