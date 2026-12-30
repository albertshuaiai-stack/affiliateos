package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.domain.ProgramStatus;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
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
public class ProgramQueryService {

    private final ProgramRepository programRepository;
    private final NetworkAccountRepository accountRepository;
    private final AffiliateNetworkRepository networkRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public ProgramQueryService(
            ProgramRepository programRepository,
            NetworkAccountRepository accountRepository,
            AffiliateNetworkRepository networkRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.programRepository = programRepository;
        this.accountRepository = accountRepository;
        this.networkRepository = networkRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<ProgramView> listPrograms(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            UUID networkAccountId,
            String status,
            boolean includeArchived
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AffiliatePermissions.READ);
        NetworkAccountQueryService.validatePagination(page, size);
        if (includeArchived
                && !authorizationService.hasPermission(actorUserId, workspaceId, AffiliatePermissions.MANAGE)) {
            throw new WorkspaceAccessDeniedException();
        }
        ProgramStatus filter = parseStatus(status);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))
        );
        Specification<Program> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (networkAccountId != null) {
                predicates.add(cb.equal(root.get("networkAccountId"), networkAccountId));
            }
            if (filter != null) {
                predicates.add(cb.equal(root.get("status"), filter));
            }
            if (!includeArchived) {
                predicates.add(cb.notEqual(root.get("status"), ProgramStatus.ARCHIVED));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Program> programs = programRepository.findAll(specification, pageable);
        Set<UUID> accountIds = programs.getContent().stream()
                .map(Program::getNetworkAccountId)
                .collect(Collectors.toSet());
        Map<UUID, String> networkCodes = networkCodesByAccount(accountIds);

        return programs.map(program -> ProgramView.from(
                program,
                networkCodes.getOrDefault(program.getNetworkAccountId(), "")
        ));
    }

    @Transactional(readOnly = true)
    public ProgramView getProgram(UUID workspaceId, UUID actorUserId, UUID programId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AffiliatePermissions.READ);
        Program program = programRepository.findByIdAndWorkspaceId(programId, workspaceId)
                .orElseThrow(ProgramNotFoundException::new);
        return ProgramView.from(program, networkCodeOf(program.getNetworkAccountId()));
    }

    private Map<UUID, String> networkCodesByAccount(Set<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        List<NetworkAccount> accounts = accountRepository.findAllById(accountIds);
        Set<UUID> networkIds = accounts.stream().map(NetworkAccount::getNetworkId).collect(Collectors.toSet());
        Map<UUID, String> codesByNetwork = networkRepository.findAllById(networkIds).stream()
                .collect(Collectors.toMap(AffiliateNetwork::getId, AffiliateNetwork::getCode));
        return accounts.stream().collect(Collectors.toMap(
                NetworkAccount::getId,
                account -> codesByNetwork.getOrDefault(account.getNetworkId(), "")
        ));
    }

    private String networkCodeOf(UUID accountId) {
        return accountRepository.findById(accountId)
                .flatMap(account -> networkRepository.findById(account.getNetworkId()))
                .map(AffiliateNetwork::getCode)
                .orElse("");
    }

    static ProgramStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return ProgramStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException("Status filter is invalid.");
        }
    }
}
