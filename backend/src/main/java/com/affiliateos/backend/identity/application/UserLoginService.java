package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.platform.security.DummyPasswordHash;

import com.affiliateos.backend.identity.domain.RefreshSession;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.identity.web.UserLoginRequest;
import com.affiliateos.backend.identity.web.UserLoginResponse;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class UserLoginService {

    private static final long ACCESS_TOKEN_TTL_SECONDS = 600;
    private static final long REFRESH_TOKEN_TTL_SECONDS = 30L * 24 * 60 * 60;

    private final UserAccountRepository userRepository;
    private final RefreshSessionRepository refreshSessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final RefreshTokenGenerator refreshTokenGenerator;
    private final DummyPasswordHash dummyPasswordHash;

    public UserLoginService(
            UserAccountRepository userRepository,
            RefreshSessionRepository refreshSessionRepository,
            PasswordEncoder passwordEncoder,
            JwtEncoder jwtEncoder,
            RefreshTokenGenerator refreshTokenGenerator,
            DummyPasswordHash dummyPasswordHash
    ) {
        this.userRepository = userRepository;
        this.refreshSessionRepository = refreshSessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.refreshTokenGenerator = refreshTokenGenerator;
        this.dummyPasswordHash = dummyPasswordHash;
    }

    @Transactional
    public UserLoginResponse login(UserLoginRequest request) {

        String normalizedEmail = request.email().trim();

        Optional<UserAccount> userOptional =
                userRepository.findByEmailIgnoreCase(normalizedEmail);

        String candidatePasswordHash = userOptional
                .map(UserAccount::getPasswordHash)
                .orElseGet(dummyPasswordHash::getHash);

        boolean passwordMatches = passwordEncoder.matches(
                request.password(),
                candidatePasswordHash
        );

        if (userOptional.isEmpty()
                || !userOptional.get().isActive()
                || !passwordMatches) {
            throw new InvalidCredentialsException();
        }

        UserAccount user = userOptional.get();

        Instant now = Instant.now();
        Instant accessExpiresAt = now.plusSeconds(ACCESS_TOKEN_TTL_SECONDS);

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

        String rawRefreshToken = refreshTokenGenerator.generateToken();
        String refreshTokenHash =
                refreshTokenGenerator.hashToken(rawRefreshToken);

        UUID familyId = UUID.randomUUID();

        RefreshSession refreshSession = new RefreshSession(
                user,
                familyId,
                refreshTokenHash,
                now.plusSeconds(REFRESH_TOKEN_TTL_SECONDS),
                null,
                null,
                null
        );

        refreshSessionRepository.save(refreshSession);

        user.recordSuccessfulLogin();

        return new UserLoginResponse(
                user.getId(),
                user.getEmail(),
                accessToken,
                "Bearer",
                ACCESS_TOKEN_TTL_SECONDS,
                rawRefreshToken,
                REFRESH_TOKEN_TTL_SECONDS
        );
    }
}
