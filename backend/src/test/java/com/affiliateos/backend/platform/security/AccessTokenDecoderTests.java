package com.affiliateos.backend.platform.security;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AccessTokenDecoderTests {

    private static KeyPair signingKeyPair;
    private static KeyPair wrongKeyPair;

    private static JwtDecoder decoder;
    private static final Instant TEST_NOW =
            Instant.parse("2026-12-20T12:00:00Z");

    @BeforeAll
    static void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);

        signingKeyPair = generator.generateKeyPair();
        wrongKeyPair = generator.generateKeyPair();

        decoder = createDecoder(
                (RSAPublicKey) signingKeyPair.getPublic(),
                Clock.fixed(TEST_NOW, ZoneOffset.UTC)
        );
    }

    private static JwtDecoder createDecoder(
            RSAPublicKey publicKey,
            Clock clock
    ) {
        NimbusJwtDecoder jwtDecoder = NimbusJwtDecoder
                .withPublicKey(publicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();

        jwtDecoder.setJwtValidator(JwtKeyConfiguration.jwtValidator(clock));

        return jwtDecoder;
    }

    @Test
    void shouldRejectAccessTokenWithoutIssuedAt() throws Exception {
        String token = createTokenWithIssuedAt(
                null,
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectAccessTokenWithFutureIssuedAt() throws Exception {
        String token = createTokenWithIssuedAt(
                TEST_NOW.plusSeconds(1),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldAcceptAccessTokenWhoseIssuedAtEqualsCurrentTime()
            throws Exception {
        String token = createTokenWithIssuedAt(
                TEST_NOW,
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        Jwt decoded = decoder.decode(token);

        assertEquals(TEST_NOW, decoded.getIssuedAt());
    }

    @Test
    void shouldAcceptValidAccessToken() throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                List.of("affiliateos-api"),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        Jwt decoded = decoder.decode(token);

        assertEquals("affiliateos", decoded.getClaims().get("iss"));
        assertEquals("access", decoded.getClaimAsString("token_type"));
        assertEquals(
                List.of("affiliateos-api"),
                decoded.getAudience()
        );
    }

    @Test
    void shouldRejectMissingAudience() throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                null,
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectWrongAudience() throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                List.of("another-service"),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldAcceptMultipleAudiencesWhenExpectedAudienceIsPresent()
            throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                List.of("another-service", "affiliateos-api"),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        Jwt decoded = decoder.decode(token);

        assertEquals(
                List.of("another-service", "affiliateos-api"),
                decoded.getAudience()
        );
    }

    @Test
    void shouldRejectMultipleAudiencesWithoutExpectedAudience()
            throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                List.of("service-a", "service-b"),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectWrongIssuer() throws Exception {
        String token = createToken(
                "untrusted-issuer",
                "access",
                TEST_NOW.plusSeconds(600),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectMissingIssuer() throws Exception {
        String token = createToken(
                null,
                "access",
                TEST_NOW.plusSeconds(600),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectWrongTokenType() throws Exception {
        String token = createToken(
                "affiliateos",
                "refresh",
                TEST_NOW.plusSeconds(600),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectMissingTokenType() throws Exception {
        String token = createToken(
                "affiliateos",
                null,
                TEST_NOW.plusSeconds(600),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectExpiredToken() throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW.minusSeconds(60),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectTokenWhoseExpirationEqualsCurrentTime() throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW,
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectTokenWithoutExpiration() throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                null,
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldAcceptTokenWhoseNotBeforeEqualsCurrentTime() throws Exception {
        String token = createTokenWithNotBefore(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                TEST_NOW,
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        Jwt decoded = decoder.decode(token);

        assertEquals("affiliateos", decoded.getClaims().get("iss"));
    }

    @Test
    void shouldRejectTokenWithFutureNotBefore() throws Exception {
        String token = createTokenWithNotBefore(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                TEST_NOW.plusSeconds(1),
                (RSAPrivateKey) signingKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectTokenSignedWithNonRs256Algorithm() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("affiliateos")
                .subject("test-user")
                .audience(List.of("affiliateos-api"))
                .issueTime(Date.from(TEST_NOW.minusSeconds(30)))
                .expirationTime(Date.from(TEST_NOW.plusSeconds(600)))
                .claim("token_type", "access")
                .build();

        SignedJWT signedJWT = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS384)
                        .type(JOSEObjectType.JWT)
                        .build(),
                claims
        );

        signedJWT.sign(
                new RSASSASigner(
                        (RSAPrivateKey) signingKeyPair.getPrivate()
                )
        );

        String token = signedJWT.serialize();

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    @Test
    void shouldRejectTokenWithInvalidSignature() throws Exception {
        String token = createToken(
                "affiliateos",
                "access",
                TEST_NOW.plusSeconds(600),
                (RSAPrivateKey) wrongKeyPair.getPrivate()
        );

        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    private static String createTokenWithIssuedAt(
            Instant issuedAt,
            RSAPrivateKey privateKey
    ) throws Exception {
        JWTClaimsSet.Builder claimsBuilder = new JWTClaimsSet.Builder()
                .issuer("affiliateos")
                .subject("test-user")
                .audience(List.of("affiliateos-api"))
                .expirationTime(Date.from(TEST_NOW.plusSeconds(600)))
                .claim("token_type", "access");

        if (issuedAt != null) {
            claimsBuilder.issueTime(Date.from(issuedAt));
        }

        SignedJWT signedJWT = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .type(JOSEObjectType.JWT)
                        .build(),
                claimsBuilder.build()
        );

        signedJWT.sign(new RSASSASigner(privateKey));

        return signedJWT.serialize();
    }

    private static String createToken(
            String issuer,
            String tokenType,
            Instant expiration,
            RSAPrivateKey privateKey
    ) throws Exception {
        return createToken(
                issuer,
                tokenType,
                expiration,
                List.of("affiliateos-api"),
                privateKey
        );
    }

    private static String createToken(
            String issuer,
            String tokenType,
            Instant expiration,
            List<String> audiences,
            RSAPrivateKey privateKey
    ) throws Exception {
        return createTokenWithNotBefore(
                issuer,
                tokenType,
                expiration,
                null,
                audiences,
                privateKey
        );
    }

    private static String createTokenWithNotBefore(
            String issuer,
            String tokenType,
            Instant expiration,
            Instant notBefore,
            RSAPrivateKey privateKey
    ) throws Exception {
        return createTokenWithNotBefore(
                issuer,
                tokenType,
                expiration,
                notBefore,
                List.of("affiliateos-api"),
                privateKey
        );
    }

    private static String createTokenWithNotBefore(
            String issuer,
            String tokenType,
            Instant expiration,
            Instant notBefore,
            List<String> audiences,
            RSAPrivateKey privateKey
    ) throws Exception {

        Instant now = TEST_NOW;

        JWTClaimsSet.Builder claimsBuilder = new JWTClaimsSet.Builder()
                .subject("test-user")
                .issueTime(Date.from(now.minusSeconds(30)));

        if (expiration != null) {
            claimsBuilder.expirationTime(Date.from(expiration));
        }

        if (notBefore != null) {
            claimsBuilder.notBeforeTime(Date.from(notBefore));
        }

        if (issuer != null) {
            claimsBuilder.issuer(issuer);
        }

        if (tokenType != null) {
            claimsBuilder.claim("token_type", tokenType);
        }

        if (audiences != null) {
            claimsBuilder.audience(audiences);
        }

        SignedJWT signedJWT = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .type(JOSEObjectType.JWT)
                        .build(),
                claimsBuilder.build()
        );

        signedJWT.sign(new RSASSASigner(privateKey));

        return signedJWT.serialize();
    }
}
