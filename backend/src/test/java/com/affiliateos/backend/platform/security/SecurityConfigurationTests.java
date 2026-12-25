package com.affiliateos.backend.platform.security;

import com.affiliateos.backend.api.SystemController;
import com.affiliateos.backend.identity.web.AuthMeController;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        AuthMeController.class,
        SystemController.class
})
@Import({
        SecurityConfiguration.class,
        ApiSecurityErrorHandler.class,
        SecurityConfigurationTests.TestJwtConfiguration.class
})
class SecurityConfigurationTests {

    private static final Instant TEST_NOW =
            Instant.parse("2026-12-20T12:00:00Z");

    private static KeyPair signingKeyPair;
    private static KeyPair wrongKeyPair;

    @Autowired
    private MockMvc mockMvc;

    @BeforeAll
    static void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);

        signingKeyPair = generator.generateKeyPair();
        wrongKeyPair = generator.generateKeyPair();
    }

    @Test
    void validJwtShouldAuthenticateThroughRealSecurityFilterChain()
            throws Exception {

        String token = createToken(
                signingKeyPair,
                TEST_NOW.plusSeconds(600),
                List.of("affiliateos-api")
        );

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("test-user"))
                .andExpect(jsonPath("$.email").value("test@example.com"))
                .andExpect(jsonPath("$.tokenType").value("access"))
                .andExpect(jsonPath("$.authenticated").value(true));
    }

    @Test
    void invalidSignatureJwtShouldReturn401ProblemDetail()
            throws Exception {

        String token = createToken(
                wrongKeyPair,
                TEST_NOW.plusSeconds(600),
                List.of("affiliateos-api")
        );

        expectUnauthorized(token);
    }

    @Test
    void wrongAudienceJwtShouldReturn401ProblemDetail()
            throws Exception {

        String token = createToken(
                signingKeyPair,
                TEST_NOW.plusSeconds(600),
                List.of("another-service")
        );

        expectUnauthorized(token);
    }

    @Test
    void expiredJwtShouldReturn401ProblemDetail()
            throws Exception {

        String token = createToken(
                signingKeyPair,
                TEST_NOW.minusSeconds(60),
                List.of("affiliateos-api")
        );

        expectUnauthorized(token);
    }

    @Test
    void unauthenticatedRequestShouldReturn401ProblemDetail()
            throws Exception {

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON
                ))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Authentication required"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void invalidJwtShouldReturn401ProblemDetail()
            throws Exception {

        expectUnauthorized("invalid-token");
    }

    @Test
    void publicSystemStatusShouldBeAccessibleWithoutAuthentication()
            throws Exception {

        mockMvc.perform(get("/api/v1/system/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("affiliateos-backend"))
                .andExpect(jsonPath("$.status").value("UP"));
    }

    private void expectUnauthorized(String token) throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON
                ))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Authentication required"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private static String createToken(
            KeyPair keyPair,
            Instant expiration,
            List<String> audiences
    ) throws Exception {

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("affiliateos")
                .subject("test-user")
                .audience(audiences)
                .issueTime(Date.from(TEST_NOW.minusSeconds(30)))
                .expirationTime(Date.from(expiration))
                .claim("email", "test@example.com")
                .claim("token_type", "access")
                .build();

        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(JOSEObjectType.JWT)
                .build();

        SignedJWT signedJWT = new SignedJWT(header, claims);

        signedJWT.sign(
                new RSASSASigner((RSAPrivateKey) keyPair.getPrivate())
        );

        return signedJWT.serialize();
    }

    @TestConfiguration
    static class TestJwtConfiguration {

        @Bean
        Clock testJwtClock() {
            return Clock.fixed(TEST_NOW, ZoneOffset.UTC);
        }

        @Bean
        JwtDecoder jwtDecoder(Clock testJwtClock) {

            NimbusJwtDecoder decoder = NimbusJwtDecoder
                    .withPublicKey(
                            (RSAPublicKey) signingKeyPair.getPublic()
                    )
                    .signatureAlgorithm(SignatureAlgorithm.RS256)
                    .build();

            decoder.setJwtValidator(
                    JwtKeyConfiguration.jwtValidator(testJwtClock)
            );

            return decoder;
        }
    }
}
