package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.domain.EmailOutboxMessage;
import com.affiliateos.backend.identity.infrastructure.EmailOutboxRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.identity.web.UserRegistrationRequest;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class UserRegistrationService {

    private static final String EMAIL_VERIFICATION_EVENT_TYPE =
            "EMAIL_VERIFICATION_REQUESTED";

    private final UserAccountRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationTokenService verificationTokenService;
    private final EmailOutboxRepository emailOutboxRepository;
    private final EmailOutboxPayloadEncryptor payloadEncryptor;
    private final JsonMapper jsonMapper;

    public UserRegistrationService(
            UserAccountRepository userRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository membershipRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            EmailVerificationTokenService verificationTokenService,
            EmailOutboxRepository emailOutboxRepository,
            EmailOutboxPayloadEncryptor payloadEncryptor,
            JsonMapper jsonMapper
    ) {
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.verificationTokenService = verificationTokenService;
        this.emailOutboxRepository = emailOutboxRepository;
        this.payloadEncryptor = payloadEncryptor;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public void register(UserRegistrationRequest request) {

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new PasswordTooLongException();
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

        // Join the registration transaction through the injected Spring service.
        String rawToken = verificationTokenService.createTokenForUser(
                user.getId()
        );

        // Bind the encrypted payload to both the outbox and user identities.
        UUID outboxId = UUID.randomUUID();

        byte[] plaintext = jsonMapper.writeValueAsBytes(
                Map.of(
                        "schemaVersion", 1,
                        "userId", user.getId().toString(),
                        "verificationToken", rawToken
                )
        );

        try {
            EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                    payloadEncryptor.encrypt(
                            outboxId,
                            user.getId(),
                            plaintext
                    );

            EmailOutboxMessage outboxMessage = new EmailOutboxMessage(
                    outboxId,
                    EMAIL_VERIFICATION_EVENT_TYPE,
                    user.getId(),
                    normalizedEmail,
                    encrypted.ciphertext(),
                    encrypted.nonce(),
                    encrypted.keyVersion()
            );

            emailOutboxRepository.saveAndFlush(outboxMessage);
        } finally {
            java.util.Arrays.fill(plaintext, (byte) 0);
        }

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
