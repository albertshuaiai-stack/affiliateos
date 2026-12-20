package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.identity.web.UserRegistrationRequest;
import com.affiliateos.backend.identity.web.UserRegistrationResponse;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;

@Service
public class UserRegistrationService {

    private final UserAccountRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public UserRegistrationService(
            UserAccountRepository userRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository membershipRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserRegistrationResponse register(UserRegistrationRequest request) {

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new EmailAlreadyRegisteredException(normalizedEmail);
        }

        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(
                "Password must not exceed 72 UTF-8 bytes."
            );
        }

        Role ownerRole = roleRepository.findByCode("OWNER")
                .orElseThrow(() -> new IllegalStateException(
                    "Required system role OWNER was not initialized."
                ));

        String workspaceName = request.workspaceName();

        if (workspaceName == null || workspaceName.isBlank()) {
            workspaceName = request.displayName().trim() + "'s Workspace";
        }

        String workspaceSlug = generateUniqueSlug(workspaceName);

        String encodedPassword = passwordEncoder.encode(request.password());

        Workspace workspace = workspaceRepository.save(
            new Workspace(workspaceName, workspaceSlug)
        );

        UserAccount user = userRepository.save(
            new UserAccount(
                normalizedEmail,
                request.displayName(),
                encodedPassword
            )
        );

        WorkspaceMembership membership =
            new WorkspaceMembership(workspace, user);

        membership.assignRole(ownerRole);

        membershipRepository.save(membership);

        return new UserRegistrationResponse(
            user.getId(),
            workspace.getId(),
            membership.getId(),
            user.getEmail(),
            workspace.getName(),
            workspace.getSlug(),
            user.getStatus().name(),
            "Account and default workspace created successfully."
        );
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
            String suffix = UUID.randomUUID().toString()
                    .substring(0, 8);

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
