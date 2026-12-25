package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.application.RefreshTokenRotationService.RotationResult;
import com.affiliateos.backend.identity.application.RefreshTokenRotationService.Outcome;
import com.affiliateos.backend.identity.web.RefreshTokenResponse;

import org.springframework.stereotype.Service;

@Service
public class RefreshTokenService {

    private final RefreshTokenRotationService rotationService;

    public RefreshTokenService(
            RefreshTokenRotationService rotationService
    ) {
        this.rotationService = rotationService;
    }

    public RefreshTokenResponse refresh(String rawRefreshToken) {

        RotationResult result = rotationService.rotate(rawRefreshToken);

        if (result.outcome() == Outcome.SUCCESS) {
            return result.response();
        }

        // Replay revocation is committed by the rotation transaction.
        throw new InvalidRefreshTokenException();
    }
}
