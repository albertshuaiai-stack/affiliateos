package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EmailOutboxPayloadEncryptorTests {

    private static final String KEY =
            Base64.getEncoder().encodeToString(new byte[32]);

    private static final String KEY_VERSION = "outbox-key-v1";

    private static final UUID OUTBOX_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");

    private static final UUID USER_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000002");

    private static final byte[] PLAINTEXT =
            "{\"token\":\"sensitive-verification-token\"}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);

    private EmailOutboxPayloadEncryptor encryptor;

    @BeforeEach
    void setUp() {
        encryptor = new EmailOutboxPayloadEncryptor(
                KEY,
                KEY_VERSION
        );
    }

    @Test
    void shouldEncryptAndDecryptPayloadSuccessfully() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        byte[] decrypted = encryptor.decrypt(
                OUTBOX_ID,
                USER_ID,
                encrypted.ciphertext(),
                encrypted.nonce(),
                encrypted.keyVersion()
        );

        assertArrayEquals(PLAINTEXT, decrypted);
        assertEquals(KEY_VERSION, encrypted.keyVersion());
        assertEquals(12, encrypted.nonce().length);
        assertEquals(PLAINTEXT.length + 16, encrypted.ciphertext().length);
    }

    @Test
    void shouldGenerateDifferentNonceForRepeatedEncryption() {
        EmailOutboxPayloadEncryptor.EncryptedPayload first =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        EmailOutboxPayloadEncryptor.EncryptedPayload second =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        assertFalse(
                Arrays.equals(first.nonce(), second.nonce()),
                "Repeated encryption must use independently generated nonces"
        );

        assertFalse(
                Arrays.equals(first.ciphertext(), second.ciphertext()),
                "Repeated encryption should produce different ciphertext"
        );
    }

    @Test
    void shouldRejectDecryptionWithDifferentOutboxId() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        UUID differentOutboxId = UUID.randomUUID();

        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        differentOutboxId,
                        USER_ID,
                        encrypted.ciphertext(),
                        encrypted.nonce(),
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectDecryptionWithDifferentUserId() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        UUID differentUserId = UUID.randomUUID();

        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        OUTBOX_ID,
                        differentUserId,
                        encrypted.ciphertext(),
                        encrypted.nonce(),
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectTamperedCiphertext() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        byte[] tamperedCiphertext = encrypted.ciphertext();
        tamperedCiphertext[0] ^= 0x01;

        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        tamperedCiphertext,
                        encrypted.nonce(),
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectTamperedAuthenticationTag() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        byte[] tamperedCiphertext = encrypted.ciphertext();
        int lastIndex = tamperedCiphertext.length - 1;
        tamperedCiphertext[lastIndex] ^= 0x01;

        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        tamperedCiphertext,
                        encrypted.nonce(),
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectIncorrectKeyVersion() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        encrypted.ciphertext(),
                        encrypted.nonce(),
                        "outbox-key-v2"
                )
        );
    }

    @Test
    void shouldRejectInvalidBase64Key() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailOutboxPayloadEncryptor(
                        "not-valid-base64!",
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectKeyWithIncorrectLength() {
        String shortKey = Base64.getEncoder()
                .encodeToString(new byte[16]);

        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailOutboxPayloadEncryptor(
                        shortKey,
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectBlankKeyVersion() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailOutboxPayloadEncryptor(
                        KEY,
                        " "
                )
        );
    }

    @Test
    void shouldRejectDecryptionWithTamperedNonce() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        byte[] tamperedNonce = encrypted.nonce();
        tamperedNonce[0] ^= 0x01;

        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        encrypted.ciphertext(),
                        tamperedNonce,
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectDecryptionWithDifferentEncryptionKey() {
        byte[] differentKeyBytes = new byte[32];
        differentKeyBytes[0] = 0x01;

        String differentKey = Base64.getEncoder()
                .encodeToString(differentKeyBytes);

        EmailOutboxPayloadEncryptor differentEncryptor =
                new EmailOutboxPayloadEncryptor(
                        differentKey,
                        KEY_VERSION
                );

        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        assertThrows(
                IllegalArgumentException.class,
                () -> differentEncryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        encrypted.ciphertext(),
                        encrypted.nonce(),
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectKeyVersionLongerThanDatabaseColumnLimit() {
        String oversizedVersion = "v".repeat(51);

        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailOutboxPayloadEncryptor(
                        KEY,
                        oversizedVersion
                )
        );
    }

    @Test
    void shouldDefensivelyCopyArraysPassedToEncryptedPayload() {
        byte[] originalCiphertext = new byte[16];
        byte[] originalNonce = new byte[12];

        Arrays.fill(originalCiphertext, (byte) 0x11);
        Arrays.fill(originalNonce, (byte) 0x22);

        EmailOutboxPayloadEncryptor.EncryptedPayload payload =
                new EmailOutboxPayloadEncryptor.EncryptedPayload(
                        originalCiphertext,
                        originalNonce,
                        KEY_VERSION
                );

        originalCiphertext[0] ^= 0x01;
        originalNonce[0] ^= 0x01;

        assertEquals(0x11, payload.ciphertext()[0] & 0xff);
        assertEquals(0x22, payload.nonce()[0] & 0xff);
    }

    @Test
    void shouldRejectEmptyPlaintext() {
        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.encrypt(
                        OUTBOX_ID,
                        USER_ID,
                        new byte[0]
                )
        );
    }

    @Test
    void shouldRejectInvalidNonceLengthDuringDecryption() {
        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        new byte[16],
                        new byte[11],
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldReturnDefensiveCopiesFromEncryptedPayload() {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                encryptor.encrypt(OUTBOX_ID, USER_ID, PLAINTEXT);

        byte[] ciphertextCopy = encrypted.ciphertext();
        byte[] nonceCopy = encrypted.nonce();

        ciphertextCopy[0] ^= 0x01;
        nonceCopy[0] ^= 0x01;

        assertArrayEquals(
                PLAINTEXT,
                encryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        encrypted.ciphertext(),
                        encrypted.nonce(),
                        KEY_VERSION
                )
        );
    }

    @Test
    void shouldRejectCiphertextShorterThanAuthenticationTag() {
        assertThrows(
                IllegalArgumentException.class,
                () -> encryptor.decrypt(
                        OUTBOX_ID,
                        USER_ID,
                        new byte[15],
                        new byte[12],
                        KEY_VERSION
                )
        );
    }
}
