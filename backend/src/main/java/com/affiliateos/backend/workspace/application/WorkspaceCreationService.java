package com.affiliateos.backend.workspace.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;

@Service
public class WorkspaceCreationService {

    private static final String OWNER_ROLE_CODE = "OWNER";

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final UserAccountRepository userAccountRepository;
    private final RoleRepository roleRepository;

    public WorkspaceCreationService(
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository membershipRepository,
            UserAccountRepository userAccountRepository,
            RoleRepository roleRepository
    ) {
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.userAccountRepository = userAccountRepository;
        this.roleRepository = roleRepository;
    }

    @Transactional
    public Workspace createWorkspace(UUID userId, String workspaceName) {
        if (userId == null) {
            throw new WorkspaceAccessDeniedException();
        }

        if (workspaceName == null || workspaceName.isBlank()) {
            throw new IllegalArgumentException("Workspace name must not be blank.");
        }

        if (workspaceName.trim().length() > 120) {
            throw new IllegalArgumentException(
                    "Workspace name must not exceed 120 characters."
            );
        }

        UserAccount user = userAccountRepository.findByIdForUpdate(userId)
                .filter(UserAccount::isActive)
                .orElseThrow(WorkspaceAccessDeniedException::new);

        Role ownerRole = roleRepository.findByCode(OWNER_ROLE_CODE)
                .orElseThrow(() -> new IllegalStateException(
                        "Required system role OWNER was not initialized."
                ));

        String slug = generateUniqueSlug(workspaceName);

        Workspace workspace = workspaceRepository.save(
                new Workspace(workspaceName, slug)
        );

        WorkspaceMembership membership =
                new WorkspaceMembership(workspace, user);
        membership.assignRole(ownerRole);

        membershipRepository.save(membership);

        return workspace;
    }

    private String generateUniqueSlug(String name) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");

        if (base.isBlank()) {
            base = "workspace";
        }

        if (base.length() > 60) {
            base = base.substring(0, 60).replaceAll("-+$", "");
        }

        for (int attempt = 0; attempt < 10; attempt++) {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            String slug = base + "-" + suffix;

            if (!workspaceRepository.existsBySlug(slug)) {
                return slug;
            }
        }

        throw new IllegalStateException(
                "Unable to generate a unique workspace slug."
        );
    }
}
