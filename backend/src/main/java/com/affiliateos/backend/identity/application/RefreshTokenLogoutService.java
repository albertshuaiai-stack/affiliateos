package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.RefreshSession;
import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

        RefreshSession session = refreshSessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        // Unknown tokens are handled idempotently.
        if (session == null) {
            return;
        }

        // Revoke this login's entire token family.
        // Other independent login sessions remain unaffected.
        revocationService.revokeFamily(session.getFamilyId());
    }
}
