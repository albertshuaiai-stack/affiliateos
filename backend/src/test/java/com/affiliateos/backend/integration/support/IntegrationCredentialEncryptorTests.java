package com.affiliateos.backend.integration.support;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntegrationCredentialEncryptorTests {

    private static final String KEY =
            Base64.getEncoder().encodeToString(new byte[32]);

    private static final UUID WORKSPACE_ID =
            UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID CONNECTION_ID =
            UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final String KIND = "OAUTH_TOKEN";
    private static final int SCHEMA_VERSION = 1;

    private final IntegrationCredentialEncryptor encryptor =
            new IntegrationCredentialEncryptor(KEY, "test-v1");

    @Test
    void shouldRoundTripAesGcmCiphertext() {
        byte[] plaintext = "{\"accessToken\":\"secret-value\"}"
                .getBytes(StandardCharsets.UTF_8);

        IntegrationCredentialEncryptor.EncryptedCredential encrypted =
                encryptor.encrypt(WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION, plaintext);

        assertEquals("test-v1", encrypted.keyVersion());
        assertEquals(12, encrypted.nonce().length);
        assertFalse(new String(encrypted.ciphertext(), StandardCharsets.ISO_8859_1)
                .contains("secret-value"));
        byte[] decrypted = encryptor.decrypt(
                WORKSPACE_ID,
                CONNECTION_ID,
                KIND,
                SCHEMA_VERSION,
                encrypted.ciphertext(),
                encrypted.nonce(),
                "test-v1"
        );
        assertArrayEquals(plaintext, decrypted);
    }

    @Test
    void shouldUseFreshNoncePerEncryption() {
        byte[] plaintext = "{\"accessToken\":\"v\"}".getBytes(StandardCharsets.UTF_8);
        IntegrationCredentialEncryptor.EncryptedCredential first =
                encryptor.encrypt(WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION, plaintext);
        IntegrationCredentialEncryptor.EncryptedCredential second =
                encryptor.encrypt(WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION, plaintext);
        assertFalse(java.util.Arrays.equals(first.nonce(), second.nonce()));
        assertFalse(java.util.Arrays.equals(first.ciphertext(), second.ciphertext()));
    }

    @Test
    void shouldRejectCiphertextBoundToAnotherWorkspaceConnectionKindOrSchema() {
        byte[] plaintext = "{\"accessToken\":\"v\"}".getBytes(StandardCharsets.UTF_8);
        IntegrationCredentialEncryptor.EncryptedCredential encrypted =
                encryptor.encrypt(WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION, plaintext);
        UUID otherWorkspace = UUID.randomUUID();
        UUID otherConnection = UUID.randomUUID();

        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                otherWorkspace, CONNECTION_ID, KIND, SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "test-v1"));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, otherConnection, KIND, SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "test-v1"));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, CONNECTION_ID, "API_KEY", SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "test-v1"));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, 2,
                encrypted.ciphertext(), encrypted.nonce(), "test-v1"));
    }

    @Test
    void shouldRejectTamperedCiphertextOrNonceOrKeyVersion() {
        byte[] plaintext = "{\"accessToken\":\"v\"}".getBytes(StandardCharsets.UTF_8);
        IntegrationCredentialEncryptor.EncryptedCredential encrypted =
                encryptor.encrypt(WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION, plaintext);

        byte[] tamperedCiphertext = encrypted.ciphertext();
        tamperedCiphertext[0] ^= 0x01;
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION,
                tamperedCiphertext, encrypted.nonce(), "test-v1"));

        byte[] tamperedNonce = encrypted.nonce();
        tamperedNonce[0] ^= 0x01;
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION,
                encrypted.ciphertext(), tamperedNonce, "test-v1"));

        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "other-version"));
    }

    @Test
    void shouldRejectCiphertextEncryptedWithAnotherKey() {
        String otherKey = Base64.getEncoder().encodeToString(
                new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16,
                        17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32});
        IntegrationCredentialEncryptor other =
                new IntegrationCredentialEncryptor(otherKey, "test-v1");
        IntegrationCredentialEncryptor.EncryptedCredential encrypted = other.encrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION,
                "{\"accessToken\":\"v\"}".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION,
                encrypted.ciphertext(), encrypted.nonce(), "test-v1"));
    }

    @Test
    void shouldFailFastOnInvalidKeyConfiguration() {
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationCredentialEncryptor("", "test-v1"));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationCredentialEncryptor("not-base64!!", "test-v1"));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationCredentialEncryptor(
                        Base64.getEncoder().encodeToString(new byte[16]),
                        "test-v1"));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationCredentialEncryptor(KEY, ""));
        assertThrows(IllegalArgumentException.class,
                () -> new IntegrationCredentialEncryptor(KEY, "v".repeat(51)));
    }

    @Test
    void shouldRejectEmptyOrTooShortCiphertext() {
        assertThrows(IllegalArgumentException.class, () -> encryptor.encrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION, new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(
                WORKSPACE_ID, CONNECTION_ID, KIND, SCHEMA_VERSION,
                new byte[4], new byte[12], "test-v1"));
        assertTrue(encryptor.getKeyVersion().equals("test-v1"));
    }
}
