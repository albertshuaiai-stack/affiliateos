package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.application.RefreshTokenRotationService.RotationResult;
import com.affiliateos.backend.identity.application.RefreshTokenRotationService.Outcome;
import com.affiliateos.backend.identity.web.RefreshTokenResponse;

import org.springframework.stereotype.Service;

@Service
public class RefreshTokenService {

    private final RefreshTokenRotationService rotationService;
    private final RefreshTokenRevocationService revocationService;

    public RefreshTokenService(
            RefreshTokenRotationService rotationService,
            RefreshTokenRevocationService revocationService
    ) {
        this.rotationService = rotationService;
        this.revocationService = revocationService;
    }

    public RefreshTokenResponse refresh(String rawRefreshToken) {

        RotationResult result = rotationService.rotate(rawRefreshToken);

        if (result.outcome() == Outcome.SUCCESS) {
            return result.response();
        }

        if (result.outcome() == Outcome.REPLAY) {
            // The rotation transaction has ended and released its row lock.
            // Revoke in a separate transaction so the change is committed.
            revocationService.revokeFamily(result.familyId());
        }

        throw new InvalidRefreshTokenException();
    }
}
