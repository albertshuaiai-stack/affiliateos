package com.affiliateos.backend.membership.application;

import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class InvitationTokenGeneratorTests {

    private final InvitationTokenGenerator generator =
            new InvitationTokenGenerator();

    @Test
    void shouldGenerate43CharacterBase64UrlToken() {
        String token = generator.generateToken();

        assertEquals(43, token.length());
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"));
        assertFalse(token.contains("="));
    }

    @Test
    void generatedTokenShouldDecodeTo32Bytes() {
        byte[] decoded = Base64.getUrlDecoder()
                .decode(generator.generateToken());

        assertEquals(32, decoded.length);
    }

    @Test
    void generatedTokensShouldBeUnique() {
        Set<String> tokens = new HashSet<>();

        for (int i = 0; i < 100; i++) {
            tokens.add(generator.generateToken());
        }

        assertEquals(100, tokens.size());
    }

    @Test
    void shouldGenerate64CharacterLowercaseSha256Hash() {
        String hash = generator.hashToken("test-token");

        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"));
    }

    @Test
    void shouldMatchStandardSha256TestVector() {
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223"
                        + "b00361a396177a9cb410ff61f20015ad",
                generator.hashToken("abc")
        );
    }

    @Test
    void sameTokenShouldAlwaysProduceSameHash() {
        assertEquals(
                generator.hashToken("same-token"),
                generator.hashToken("same-token")
        );
    }

    @Test
    void differentTokensShouldProduceDifferentHashes() {
        assertNotEquals(
                generator.hashToken("first-token"),
                generator.hashToken("second-token")
        );
    }

    @Test
    void shouldRejectNullOrBlankToken() {
        assertThrows(
                IllegalArgumentException.class,
                () -> generator.hashToken(null)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> generator.hashToken(" ")
        );
    }
}
