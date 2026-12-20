package com.affiliateos.backend.identity.web;

import java.util.UUID;

public record UserLoginResponse(
        UUID userId,
        String email,
        String accessToken,
        String tokenType,
        long expiresIn,
        String refreshToken,
        long refreshExpiresIn
) {
}
