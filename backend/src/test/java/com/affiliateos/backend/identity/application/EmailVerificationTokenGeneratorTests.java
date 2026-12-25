package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailVerificationTokenGeneratorTests {

    private final EmailVerificationTokenGenerator generator =
            new EmailVerificationTokenGenerator();

    @Test
    void generateTokenMustReturn43CharacterBase64UrlToken() {
        String token = generator.generateToken();

        assertEquals(43, token.length());
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"));
        assertFalse(token.contains("="));
    }

    @Test
    void generatedTokenMustDecodeTo32RandomBytes() {
        String token = generator.generateToken();

        byte[] decoded = Base64.getUrlDecoder().decode(token);

        assertEquals(32, decoded.length);
    }

    @Test
    void generatedTokensMustBeUnique() {
        Set<String> tokens = new HashSet<>();

        for (int i = 0; i < 100; i++) {
            tokens.add(generator.generateToken());
        }

        assertEquals(100, tokens.size());
    }

    @Test
    void separateGeneratorInstancesMustGenerateIndependentTokens() {
        EmailVerificationTokenGenerator anotherGenerator =
                new EmailVerificationTokenGenerator();

        String firstToken = generator.generateToken();
        String secondToken = anotherGenerator.generateToken();

        assertFalse(firstToken.equals(secondToken));
    }

    @Test
    void hashTokenMustReturn64CharacterLowercaseHexadecimal() {
        String hash = generator.hashToken("test-token");

        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"));
    }

    @Test
    void hashTokenMustMatchStandardSha256TestVector() {
        String hash = generator.hashToken("abc");

        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223"
                        + "b00361a396177a9cb410ff61f20015ad",
                hash
        );
    }

    @Test
    void sameTokenMustAlwaysProduceSameHash() {
        String token = "email-verification-token";

        String firstHash = generator.hashToken(token);
        String secondHash = generator.hashToken(token);

        assertEquals(firstHash, secondHash);
    }

    @Test
    void differentTokensMustProduceDifferentHashes() {
        String firstHash = generator.hashToken("first-token");
        String secondHash = generator.hashToken("second-token");

        assertFalse(firstHash.equals(secondHash));
    }

    @Test
    void hashTokenMustRejectNull() {
        assertThrows(
                IllegalArgumentException.class,
                () -> generator.hashToken(null)
        );
    }

    @Test
    void hashTokenMustRejectEmptyString() {
        assertThrows(
                IllegalArgumentException.class,
                () -> generator.hashToken("")
        );
    }

    @Test
    void hashTokenMustRejectWhitespaceOnlyString() {
        assertThrows(
                IllegalArgumentException.class,
                () -> generator.hashToken("   ")
        );
    }
}
