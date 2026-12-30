package com.affiliateos.backend.affiliate.application;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AffiliateCredentialEncryptorTests {

    private static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final UUID WORKSPACE = UUID.randomUUID();
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final int SCHEMA_VERSION = 1;

    private final AffiliateCredentialEncryptor encryptor =
            new AffiliateCredentialEncryptor(KEY, "k1");

    @Test
    void roundTripEncryptsAndDecryptsCredentialPayload() {
        byte[] plaintext = "{\"apiKey\":\"secret\",\"publisherId\":\"4216\"}".getBytes(StandardCharsets.UTF_8);
        AffiliateCredentialEncryptor.EncryptedCredential encrypted =
                encryptor.encrypt(WORKSPACE, ACCOUNT, SCHEMA_VERSION, plaintext);

        assertEquals("k1", encrypted.keyVersion());
        assertEquals("k1", encryptor.getKeyVersion());
        assertEquals(12, encrypted.nonce().length);
        assertEquals(plaintext.length + 16, encrypted.ciphertext().length);
        assertNotEquals(new String(plaintext, StandardCharsets.UTF_8),
                new String(encrypted.ciphertext(), StandardCharsets.ISO_8859_1));

        byte[] decrypted = encryptor.decrypt(WORKSPACE, ACCOUNT, SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "k1");
        assertArrayEquals(plaintext, decrypted);
    }

    @Test
    void encryptUsesFreshNonceAndProducesDifferentCiphertext() {
        byte[] plaintext = "{\"apiKey\":\"secret\"}".getBytes(StandardCharsets.UTF_8);
        var first = encryptor.encrypt(WORKSPACE, ACCOUNT, SCHEMA_VERSION, plaintext);
        var second = encryptor.encrypt(WORKSPACE, ACCOUNT, SCHEMA_VERSION, plaintext);

        assertFalse(java.util.Arrays.equals(first.nonce(), second.nonce()));
        assertFalse(java.util.Arrays.equals(first.ciphertext(), second.ciphertext()));
    }

    @Test
    void aadBindsWorkspaceAccountAndSchemaVersion() {
        byte[] plaintext = "payload".getBytes(StandardCharsets.UTF_8);
        var encrypted = encryptor.encrypt(WORKSPACE, ACCOUNT, SCHEMA_VERSION, plaintext);

        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                UUID.randomUUID(), ACCOUNT, SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "k1"));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE, UUID.randomUUID(), SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "k1"));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE, ACCOUNT, SCHEMA_VERSION + 1,
                encrypted.ciphertext(), encrypted.nonce(), "k1"));
    }

    @Test
    void tamperingAndKeyVersionMismatchAreRejected() {
        byte[] plaintext = "payload".getBytes(StandardCharsets.UTF_8);
        var encrypted = encryptor.encrypt(WORKSPACE, ACCOUNT, SCHEMA_VERSION, plaintext);

        byte[] tamperedCiphertext = encrypted.ciphertext();
        tamperedCiphertext[tamperedCiphertext.length - 1] ^= 0x01;
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE, ACCOUNT, SCHEMA_VERSION,
                tamperedCiphertext, encrypted.nonce(), "k1"));

        byte[] tamperedNonce = encrypted.nonce();
        tamperedNonce[0] ^= 0x01;
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE, ACCOUNT, SCHEMA_VERSION,
                encrypted.ciphertext(), tamperedNonce, "k1"));

        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE, ACCOUNT, SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "k2"));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE, ACCOUNT, SCHEMA_VERSION,
                encrypted.ciphertext(), new byte[11], "k1"));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE, ACCOUNT, SCHEMA_VERSION,
                new byte[15], encrypted.nonce(), "k1"));
    }

    @Test
    void validatesInputsAndKeyMaterial() {
        byte[] plaintext = "payload".getBytes(StandardCharsets.UTF_8);

        assertThrows(IllegalArgumentException.class, () -> encryptor.encrypt(
                WORKSPACE, ACCOUNT, SCHEMA_VERSION, new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> encryptor.encrypt(
                WORKSPACE, ACCOUNT, 0, plaintext));
        assertThrows(NullPointerException.class, () -> encryptor.encrypt(
                null, ACCOUNT, SCHEMA_VERSION, plaintext));

        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptor(null, "k1"));
        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptor(" ", "k1"));
        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptor("!!!not-base64!!!", "k1"));
        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptor("AAAAAAAAAAAAAAAAAAAAAA==", "k1"));
        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptor(KEY, " "));
        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptor(KEY, "k".repeat(51)));
    }

    @Test
    void encryptedPayloadDefensivelyCopiesArrays() {
        byte[] plaintext = "payload".getBytes(StandardCharsets.UTF_8);
        var encrypted = encryptor.encrypt(WORKSPACE, ACCOUNT, SCHEMA_VERSION, plaintext);
        byte[] originalCiphertext = encrypted.ciphertext();
        byte[] originalNonce = encrypted.nonce();

        byte[] mutatedCiphertext = encrypted.ciphertext();
        mutatedCiphertext[0] ^= 0x01;
        byte[] mutatedNonce = encrypted.nonce();
        mutatedNonce[0] ^= 0x01;

        assertArrayEquals(originalCiphertext, encrypted.ciphertext());
        assertArrayEquals(originalNonce, encrypted.nonce());
    }
}
