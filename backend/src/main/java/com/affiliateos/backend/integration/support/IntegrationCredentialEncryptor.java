package com.affiliateos.backend.integration.support;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/**
 * Integration credential Vault encryptor: AES-256-GCM with an independent key
 * and AAD bound to workspace, connection, credential kind and schema version
 * (4.11 design §7):
 *
 * <pre>
 * AAD = workspace_id(16B) || connection_id(16B) || credential_kind(UTF8) || schema_version(4B big-endian)
 * </pre>
 *
 * <p>Ciphertext cannot be replayed across tenants, connections, credential
 * kinds or schema versions. The key is loaded from configuration
 * ({@code affiliateos.integration.credentials-encryption.key}) and never
 * stored in the database or logs. This class deliberately does not read the
 * environment itself.</p>
 *
 * <p>Key rotation (Phase 1, review P2-4): a single key/key_version is loaded at
 * startup and every stored credential records the key_version it was encrypted
 * with. Rotating to a new key requires re-encrypting existing credentials with
 * the new key (retaining the previous key only for the duration of that
 * migration); the multi-key decrypt path is a later phase. A ciphertext whose
 * key_version differs from the configured one cannot be decrypted.</p>
 */
public final class IntegrationCredentialEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";

    private static final int KEY_LENGTH_BYTES = 32;
    private static final int MAX_KEY_VERSION_LENGTH = 50;
    private static final int NONCE_LENGTH_BYTES = 12;
    private static final int AUTHENTICATION_TAG_LENGTH_BITS = 128;
    private static final int AUTHENTICATION_TAG_LENGTH_BYTES = 16;

    private final SecretKeySpec secretKey;
    private final String keyVersion;
    private final SecureRandom secureRandom;

    public IntegrationCredentialEncryptor(
            String base64EncodedKey,
            String keyVersion
    ) {
        this(base64EncodedKey, keyVersion, new SecureRandom());
    }

    IntegrationCredentialEncryptor(
            String base64EncodedKey,
            String keyVersion,
            SecureRandom secureRandom
    ) {
        if (base64EncodedKey == null || base64EncodedKey.isBlank()) {
            throw new IllegalArgumentException("Integration credentials encryption key cannot be null or blank");
        }
        if (keyVersion == null || keyVersion.isBlank()) {
            throw new IllegalArgumentException("Integration credentials encryption key version cannot be null or blank");
        }
        if (keyVersion.length() > MAX_KEY_VERSION_LENGTH) {
            throw new IllegalArgumentException("Integration credentials encryption key version cannot exceed 50 characters");
        }

        this.secureRandom = Objects.requireNonNull(secureRandom, "SecureRandom cannot be null");

        byte[] decodedKey;
        try {
            decodedKey = Base64.getDecoder().decode(base64EncodedKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Integration credentials encryption key must be valid standard Base64", exception);
        }
        if (decodedKey.length != KEY_LENGTH_BYTES) {
            Arrays.fill(decodedKey, (byte) 0);
            throw new IllegalArgumentException("Integration credentials encryption key must decode to exactly 32 bytes");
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
            UUID connectionId,
            String credentialKind,
            int credentialSchemaVersion,
            byte[] plaintext
    ) {
        validateArguments(workspaceId, connectionId, credentialKind, credentialSchemaVersion);
        Objects.requireNonNull(plaintext, "Plaintext cannot be null");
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
            cipher.updateAAD(buildAssociatedData(
                    workspaceId,
                    connectionId,
                    credentialKind,
                    credentialSchemaVersion
            ));
            byte[] ciphertext = cipher.doFinal(plaintext);
            return new EncryptedCredential(ciphertext, nonce, keyVersion);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to encrypt integration credential", exception);
        }
    }

    public byte[] decrypt(
            UUID workspaceId,
            UUID connectionId,
            String credentialKind,
            int credentialSchemaVersion,
            byte[] ciphertext,
            byte[] nonce,
            String suppliedKeyVersion
    ) {
        validateArguments(workspaceId, connectionId, credentialKind, credentialSchemaVersion);
        Objects.requireNonNull(ciphertext, "Ciphertext cannot be null");
        Objects.requireNonNull(nonce, "Nonce cannot be null");
        Objects.requireNonNull(suppliedKeyVersion, "Encryption key version cannot be null");
        if (!keyVersion.equals(suppliedKeyVersion)) {
            throw new IllegalArgumentException("Integration credentials encryption key version does not match");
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
            cipher.updateAAD(buildAssociatedData(
                    workspaceId,
                    connectionId,
                    credentialKind,
                    credentialSchemaVersion
            ));
            return cipher.doFinal(ciphertext);
        } catch (AEADBadTagException exception) {
            throw new IllegalArgumentException("Integration credential authentication failed", exception);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to decrypt integration credential", exception);
        }
    }

    private static void validateArguments(
            UUID workspaceId,
            UUID connectionId,
            String credentialKind,
            int credentialSchemaVersion
    ) {
        Objects.requireNonNull(workspaceId, "Workspace ID cannot be null");
        Objects.requireNonNull(connectionId, "Connection ID cannot be null");
        if (credentialKind == null || credentialKind.isBlank()) {
            throw new IllegalArgumentException("Credential kind cannot be null or blank");
        }
        if (credentialSchemaVersion < 1) {
            throw new IllegalArgumentException("Credential schema version must be >= 1");
        }
    }

    private static byte[] buildAssociatedData(
            UUID workspaceId,
            UUID connectionId,
            String credentialKind,
            int credentialSchemaVersion
    ) {
        byte[] kindBytes = credentialKind.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(16 + 16 + kindBytes.length + 4)
                .putLong(workspaceId.getMostSignificantBits())
                .putLong(workspaceId.getLeastSignificantBits())
                .putLong(connectionId.getMostSignificantBits())
                .putLong(connectionId.getLeastSignificantBits())
                .put(kindBytes)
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
