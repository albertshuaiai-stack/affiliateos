package com.affiliateos.backend.platform.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.affiliateos.backend.identity.application.ActiveUserAccessTokenValidator;

import org.springframework.context.annotation.Bean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Configuration
@EnableConfigurationProperties(JwtKeyProperties.class)
public class JwtKeyConfiguration {

    private static final String KEY_ID = "affiliateos-local-2026";

    private final RSAPrivateKey privateKey;
    private final RSAPublicKey publicKey;

    public JwtKeyConfiguration(JwtKeyProperties properties) {
        try {
            String privatePath = properties.getPrivateKeyPath();
            String publicPath = properties.getPublicKeyPath();

            KeyFactory keyFactory = KeyFactory.getInstance("RSA");

            String privatePem = Files.readString(Path.of(privatePath));
            String publicPem = Files.readString(Path.of(publicPath));

            byte[] privateBytes = Base64.getDecoder().decode(
                    privatePem
                            .replace("-----BEGIN PRIVATE KEY-----", "")
                            .replace("-----END PRIVATE KEY-----", "")
                            .replaceAll("\\s", "")
            );

            byte[] publicBytes = Base64.getDecoder().decode(
                    publicPem
                            .replace("-----BEGIN PUBLIC KEY-----", "")
                            .replace("-----END PUBLIC KEY-----", "")
                            .replaceAll("\\s", "")
            );

            this.privateKey = (RSAPrivateKey) keyFactory.generatePrivate(
                    new PKCS8EncodedKeySpec(privateBytes)
            );

            this.publicKey = (RSAPublicKey) keyFactory.generatePublic(
                    new X509EncodedKeySpec(publicBytes)
            );

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Unable to load AffiliateOS JWT RSA keys.",
                    exception
            );
        }

        validateKeyPair(this.privateKey, this.publicKey);
    }

    static void validateKeyPair(
            RSAPrivateKey privateKey,
            RSAPublicKey publicKey
    ) {
        if (privateKey.getModulus().bitLength() < 2048) {
            throw new IllegalStateException(
                    "Configured AffiliateOS JWT RSA private key must be at least 2048 bits."
            );
        }

        if (publicKey.getModulus().bitLength() < 2048) {
            throw new IllegalStateException(
                    "Configured AffiliateOS JWT RSA public key must be at least 2048 bits."
            );
        }

        try {
            byte[] challenge = new byte[32];
            new SecureRandom().nextBytes(challenge);

            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(privateKey);
            signer.update(challenge);
            byte[] signedChallenge = signer.sign();

            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(publicKey);
            verifier.update(challenge);

            if (!verifier.verify(signedChallenge)) {
                throw new IllegalStateException(
                        "Configured AffiliateOS JWT RSA public and private keys do not match."
                );
            }
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(
                    "Unable to validate AffiliateOS JWT RSA key pair.",
                    exception
            );
        }
    }

    @Bean
    public JwtEncoder jwtEncoder() {
        RSAKey rsaKey = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(KEY_ID)
                .build();

        JWKSource<SecurityContext> jwkSource =
                new ImmutableJWKSet<>(new JWKSet(rsaKey));

        return new NimbusJwtEncoder(jwkSource);
    }

    static OAuth2TokenValidator<Jwt> jwtValidator(Clock clock) {
        JwtTimestampValidator timestampValidator =
                new JwtTimestampValidator(Duration.ZERO);

        timestampValidator.setClock(clock);
        timestampValidator.setAllowEmptyExpiryClaim(false);
        timestampValidator.setAllowEmptyNotBeforeClaim(true);

        OAuth2TokenValidator<Jwt> issuedAtValidator = jwt -> {
            Instant issuedAt = jwt.getIssuedAt();

            if (issuedAt == null || issuedAt.isAfter(clock.instant())) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error(
                                "invalid_token",
                                "JWT issued-at claim is missing or in the future.",
                                null
                        )
                );
            }

            return OAuth2TokenValidatorResult.success();
        };

        OAuth2TokenValidator<Jwt> strictExpirationValidator = jwt -> {
            Instant expiresAt = jwt.getExpiresAt();

            if (expiresAt == null || !clock.instant().isBefore(expiresAt)) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error(
                                "invalid_token",
                                "JWT expiration is missing or has been reached.",
                                null
                        )
                );
            }

            return OAuth2TokenValidatorResult.success();
        };

        return JwtValidators.createDefaultWithValidators(
                java.util.List.of(
                        timestampValidator,
                        issuedAtValidator,
                        strictExpirationValidator,
                        new AccessTokenValidator()
                )
        );
    }

    @Bean
    public JwtDecoder jwtDecoder(
            ActiveUserAccessTokenValidator activeUserAccessTokenValidator
    ) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withPublicKey(publicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();

        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        jwtValidator(Clock.systemUTC()),
                        activeUserAccessTokenValidator
                )
        );

        return decoder;
    }
}
