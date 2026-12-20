package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.RefreshSession;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;
import com.affiliateos.backend.identity.web.RefreshTokenResponse;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class RefreshTokenRotationService {

    private static final long ACCESS_TOKEN_TTL_SECONDS = 600;
    private static final long REFRESH_TOKEN_TTL_SECONDS =
            30L * 24 * 60 * 60;

    private final RefreshSessionRepository refreshSessionRepository;
    private final RefreshTokenGenerator refreshTokenGenerator;
    private final JwtEncoder jwtEncoder;

    public RefreshTokenRotationService(
            RefreshSessionRepository refreshSessionRepository,
            RefreshTokenGenerator refreshTokenGenerator,
            JwtEncoder jwtEncoder
    ) {
        this.refreshSessionRepository = refreshSessionRepository;
        this.refreshTokenGenerator = refreshTokenGenerator;
        this.jwtEncoder = jwtEncoder;
    }

    @Transactional
    public RotationResult rotate(String rawRefreshToken) {

        String tokenHash =
                refreshTokenGenerator.hashToken(rawRefreshToken);

        RefreshSession current = refreshSessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        if (current == null) {
            return RotationResult.invalid();
        }

        UUID familyId = current.getFamilyId();

        // A consumed token being presented again indicates possible replay.
        if (current.getConsumedAt() != null) {
            return RotationResult.replay(familyId);
        }

        if (current.getRevokedAt() != null || current.isExpired()) {
            return RotationResult.invalid();
        }

        UserAccount user = current.getUser();

        if (!user.isActive()) {
            return RotationResult.replay(familyId);
        }

        Instant now = Instant.now();
        Instant accessExpiresAt =
                now.plusSeconds(ACCESS_TOKEN_TTL_SECONDS);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("affiliateos")
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(accessExpiresAt)
                .id(UUID.randomUUID().toString())
                .claim("token_type", "access")
                .claim("email", user.getEmail())
                .build();

        JwsHeader header = JwsHeader
                .with(SignatureAlgorithm.RS256)
                .type("JWT")
                .build();

        String accessToken = jwtEncoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();

        String newRawRefreshToken =
                refreshTokenGenerator.generateToken();

        String newTokenHash =
                refreshTokenGenerator.hashToken(newRawRefreshToken);

        RefreshSession replacement = new RefreshSession(
                user,
                familyId,
                newTokenHash,
                now.plusSeconds(REFRESH_TOKEN_TTL_SECONDS),
                current,
                current.getDeviceName(),
                current.getUserAgent()
        );

        // Persist the replacement first so its ID exists for the old row.
        refreshSessionRepository.saveAndFlush(replacement);

        current.consumeAndReplace(replacement);
        refreshSessionRepository.saveAndFlush(current);

        RefreshTokenResponse response = new RefreshTokenResponse(
                accessToken,
                "Bearer",
                ACCESS_TOKEN_TTL_SECONDS,
                newRawRefreshToken,
                REFRESH_TOKEN_TTL_SECONDS
        );

        return RotationResult.success(response);
    }

    public enum Outcome {
        SUCCESS,
        INVALID,
        REPLAY
    }

    public record RotationResult(
            Outcome outcome,
            UUID familyId,
            RefreshTokenResponse response
    ) {
        public static RotationResult success(
                RefreshTokenResponse response
        ) {
            return new RotationResult(Outcome.SUCCESS, null, response);
        }

        public static RotationResult invalid() {
            return new RotationResult(Outcome.INVALID, null, null);
        }

        public static RotationResult replay(UUID familyId) {
            return new RotationResult(Outcome.REPLAY, familyId, null);
        }
    }
}
