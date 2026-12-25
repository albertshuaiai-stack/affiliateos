package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.RefreshSession;
import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class RefreshTokenLogoutService {

    private final RefreshTokenGenerator refreshTokenGenerator;
    private final RefreshSessionRepository refreshSessionRepository;
    private final RefreshTokenRevocationService revocationService;

    public RefreshTokenLogoutService(
            RefreshTokenGenerator refreshTokenGenerator,
            RefreshSessionRepository refreshSessionRepository,
            RefreshTokenRevocationService revocationService
    ) {
        this.refreshTokenGenerator = refreshTokenGenerator;
        this.refreshSessionRepository = refreshSessionRepository;
        this.revocationService = revocationService;
    }

    @Transactional
    public void logout(String rawRefreshToken) {

        String tokenHash =
                refreshTokenGenerator.hashToken(rawRefreshToken);

        UUID familyId = refreshSessionRepository
                .findFamilyIdByTokenHash(tokenHash)
                .orElse(null);

        // Unknown tokens are handled idempotently.
        if (familyId == null) {
            return;
        }

        // Serialize logout with refresh and replay for this family.
        RefreshSession familyRoot = refreshSessionRepository
                .findFamilyRootForUpdate(familyId)
                .orElse(null);

        if (familyRoot == null) {
            return;
        }

        // Always lock the family root before locking an individual token.
        RefreshSession session = refreshSessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        if (session == null || !familyId.equals(session.getFamilyId())) {
            return;
        }

        // Revoke this login's entire token family.
        // Other independent login sessions remain unaffected.
        revocationService.revokeFamily(familyId);
    }
}
