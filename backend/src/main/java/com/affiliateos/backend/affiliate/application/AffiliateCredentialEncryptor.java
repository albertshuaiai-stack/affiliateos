package com.affiliateos.backend.affiliate.application;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/**
 * Encrypts and decrypts affiliate network account credentials using
 * AES-256-GCM with an independent key and AAD bound to workspace, account and
 * credential schema version.
 *
 * This class deliberately does not load secrets from the environment. Secret
 * loading and lifecycle management belong to the configuration layer.
 */
public final class AffiliateCredentialEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";

    private static final int KEY_LENGTH_BYTES = 32;
    private static final int MAX_KEY_VERSION_LENGTH = 50;
    private static final int NONCE_LENGTH_BYTES = 12;
    private static final int AUTHENTICATION_TAG_LENGTH_BITS = 128;
    private static final int AUTHENTICATION_TAG_LENGTH_BYTES = 16;
    private static final int AAD_LENGTH_BYTES = 16 + 16 + 4;

    private final SecretKeySpec secretKey;
    private final String keyVersion;
    private final SecureRandom secureRandom;

    public AffiliateCredentialEncryptor(
            String base64EncodedKey,
            String keyVersion
    ) {
        this(base64EncodedKey, keyVersion, new SecureRandom());
    }

    AffiliateCredentialEncryptor(
            String base64EncodedKey,
            String keyVersion,
            SecureRandom secureRandom
    ) {
        if (base64EncodedKey == null || base64EncodedKey.isBlank()) {
            throw new IllegalArgumentException("Affiliate credentials encryption key cannot be null or blank");
        }
        if (keyVersion == null || keyVersion.isBlank()) {
            throw new IllegalArgumentException("Affiliate credentials encryption key version cannot be null or blank");
        }
        if (keyVersion.length() > MAX_KEY_VERSION_LENGTH) {
            throw new IllegalArgumentException("Affiliate credentials encryption key version cannot exceed 50 characters");
        }

        this.secureRandom = Objects.requireNonNull(secureRandom, "SecureRandom cannot be null");

        byte[] decodedKey;
        try {
            decodedKey = Base64.getDecoder().decode(base64EncodedKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Affiliate credentials encryption key must be valid standard Base64", exception);
        }
        if (decodedKey.length != KEY_LENGTH_BYTES) {
            Arrays.fill(decodedKey, (byte) 0);
            throw new IllegalArgumentException("Affiliate credentials encryption key must decode to exactly 32 bytes");
        }
        try {
            this.secretKey = new SecretKeySpec(decodedKey, "AES");
        } finally {
            Arrays.fill(decodedKey, (byte) 0);
        }
        this.keyVersion = keyVersion;
    }

    public String getKeyVersion() {
        return keyVersion;
    }

    public EncryptedCredential encrypt(
            UUID workspaceId,
            UUID accountId,
            int credentialSchemaVersion,
            byte[] plaintext
    ) {
        Objects.requireNonNull(workspaceId, "Workspace ID cannot be null");
        Objects.requireNonNull(accountId, "Account ID cannot be null");
        Objects.requireNonNull(plaintext, "Plaintext cannot be null");
        if (credentialSchemaVersion < 1) {
            throw new IllegalArgumentException("Credential schema version must be >= 1");
        }
        if (plaintext.length == 0) {
            throw new IllegalArgumentException("Credential payload cannot be empty");
        }

        byte[] nonce = new byte[NONCE_LENGTH_BYTES];
        secureRandom.nextBytes(nonce);

        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    secretKey,
                    new GCMParameterSpec(AUTHENTICATION_TAG_LENGTH_BITS, nonce)
            );
            cipher.updateAAD(buildAssociatedData(workspaceId, accountId, credentialSchemaVersion));
            byte[] ciphertext = cipher.doFinal(plaintext);
            return new EncryptedCredential(ciphertext, nonce, keyVersion);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to encrypt affiliate credential", exception);
        }
    }

    public byte[] decrypt(
            UUID workspaceId,
            UUID accountId,
            int credentialSchemaVersion,
            byte[] ciphertext,
            byte[] nonce,
            String suppliedKeyVersion
    ) {
        Objects.requireNonNull(workspaceId, "Workspace ID cannot be null");
        Objects.requireNonNull(accountId, "Account ID cannot be null");
        Objects.requireNonNull(ciphertext, "Ciphertext cannot be null");
        Objects.requireNonNull(nonce, "Nonce cannot be null");
        Objects.requireNonNull(suppliedKeyVersion, "Encryption key version cannot be null");
        if (credentialSchemaVersion < 1) {
            throw new IllegalArgumentException("Credential schema version must be >= 1");
        }
        if (!keyVersion.equals(suppliedKeyVersion)) {
            throw new IllegalArgumentException("Affiliate credentials encryption key version does not match");
        }
        if (nonce.length != NONCE_LENGTH_BYTES) {
            throw new IllegalArgumentException("AES-GCM nonce must contain exactly 12 bytes");
        }
        if (ciphertext.length < AUTHENTICATION_TAG_LENGTH_BYTES) {
            throw new IllegalArgumentException("AES-GCM ciphertext is shorter than its authentication tag");
        }

        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    secretKey,
                    new GCMParameterSpec(AUTHENTICATION_TAG_LENGTH_BITS, nonce)
            );
            cipher.updateAAD(buildAssociatedData(workspaceId, accountId, credentialSchemaVersion));
            return cipher.doFinal(ciphertext);
        } catch (AEADBadTagException exception) {
            throw new IllegalArgumentException("Affiliate credential authentication failed", exception);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to decrypt affiliate credential", exception);
        }
    }

    private static byte[] buildAssociatedData(
            UUID workspaceId,
            UUID accountId,
            int credentialSchemaVersion
    ) {
        return ByteBuffer.allocate(AAD_LENGTH_BYTES)
                .putLong(workspaceId.getMostSignificantBits())
                .putLong(workspaceId.getLeastSignificantBits())
                .putLong(accountId.getMostSignificantBits())
                .putLong(accountId.getLeastSignificantBits())
                .putInt(credentialSchemaVersion)
                .array();
    }

    public record EncryptedCredential(
            byte[] ciphertext,
            byte[] nonce,
            String keyVersion
    ) {
        public EncryptedCredential {
            Objects.requireNonNull(ciphertext, "Ciphertext cannot be null");
            Objects.requireNonNull(nonce, "Nonce cannot be null");
            Objects.requireNonNull(keyVersion, "Key version cannot be null");
            if (ciphertext.length < AUTHENTICATION_TAG_LENGTH_BYTES) {
                throw new IllegalArgumentException("Encrypted payload must contain an authentication tag");
            }
            if (nonce.length != NONCE_LENGTH_BYTES) {
                throw new IllegalArgumentException("AES-GCM nonce must contain exactly 12 bytes");
            }
            if (keyVersion.isBlank() || keyVersion.length() > MAX_KEY_VERSION_LENGTH) {
                throw new IllegalArgumentException("Key version is invalid");
            }
            ciphertext = Arrays.copyOf(ciphertext, ciphertext.length);
            nonce = Arrays.copyOf(nonce, nonce.length);
        }

        @Override
        public byte[] ciphertext() {
            return Arrays.copyOf(ciphertext, ciphertext.length);
        }

        @Override
        public byte[] nonce() {
            return Arrays.copyOf(nonce, nonce.length);
        }
    }
}
