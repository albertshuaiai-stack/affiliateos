package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.platform.security.JwtTokenConstants;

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
import java.util.List;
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

        UUID familyId = refreshSessionRepository
                .findFamilyIdByTokenHash(tokenHash)
                .orElse(null);

        if (familyId == null) {
            return RotationResult.invalid();
        }

        // Serialize every operation that changes this token family.
        RefreshSession familyRoot = refreshSessionRepository
                .findFamilyRootForUpdate(familyId)
                .orElse(null);

        if (familyRoot == null) {
            return RotationResult.invalid();
        }

        // Lock order must always be family root first, current token second.
        RefreshSession current = refreshSessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        if (current == null || !familyId.equals(current.getFamilyId())) {
            return RotationResult.invalid();
        }

        // A consumed token being presented again indicates possible replay.
        // Revoke the entire family within the current transaction.
        if (current.getConsumedAt() != null) {
            refreshSessionRepository.revokeFamily(familyId, Instant.now());
            return RotationResult.replay(familyId);
        }

        if (current.getRevokedAt() != null || current.isExpired()) {
            return RotationResult.invalid();
        }

        UserAccount user = current.getUser();

        if (!user.isActive()) {
            refreshSessionRepository.revokeFamily(familyId, Instant.now());
            return RotationResult.inactiveUser(familyId);
        }

        Instant now = Instant.now();
        Instant accessExpiresAt =
                now.plusSeconds(ACCESS_TOKEN_TTL_SECONDS);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenConstants.ISSUER)
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(accessExpiresAt)
                .id(UUID.randomUUID().toString())
                .audience(List.of(JwtTokenConstants.AUDIENCE))
                .claim("token_type", JwtTokenConstants.ACCESS_TOKEN_TYPE)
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
        REPLAY,
        INACTIVE_USER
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

        public static RotationResult inactiveUser(UUID familyId) {
            return new RotationResult(Outcome.INACTIVE_USER, familyId, null);
        }
    }
}
