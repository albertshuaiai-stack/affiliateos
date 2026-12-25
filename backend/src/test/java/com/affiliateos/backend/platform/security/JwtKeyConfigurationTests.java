package com.affiliateos.backend.platform.security;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtKeyConfigurationTests {

    @Test
    void shouldAcceptMatchingRsaKeyPair() throws Exception {
        KeyPair keyPair = generateRsaKeyPair();

        assertDoesNotThrow(() -> JwtKeyConfiguration.validateKeyPair(
                (RSAPrivateKey) keyPair.getPrivate(),
                (RSAPublicKey) keyPair.getPublic()
        ));
    }

    @Test
    void shouldRejectRsaPrivateKeyBelow2048Bits() throws Exception {
        KeyPair weakKeyPair = generateRsaKeyPair(1024);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> JwtKeyConfiguration.validateKeyPair(
                        (RSAPrivateKey) weakKeyPair.getPrivate(),
                        (RSAPublicKey) weakKeyPair.getPublic()
                )
        );

        assertTrue(exception.getMessage().contains("private key"));
    }

    @Test
    void shouldRejectRsaPublicKeyBelow2048Bits() throws Exception {
        KeyPair strongPrivateKeyPair = generateRsaKeyPair(2048);
        KeyPair weakPublicKeyPair = generateRsaKeyPair(1024);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> JwtKeyConfiguration.validateKeyPair(
                        (RSAPrivateKey) strongPrivateKeyPair.getPrivate(),
                        (RSAPublicKey) weakPublicKeyPair.getPublic()
                )
        );

        assertTrue(exception.getMessage().contains("public key"));
    }

    @Test
    void shouldRejectMismatchedRsaKeyPair() throws Exception {
        KeyPair signingKeyPair = generateRsaKeyPair(2048);
        KeyPair differentKeyPair = generateRsaKeyPair(2048);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> JwtKeyConfiguration.validateKeyPair(
                        (RSAPrivateKey) signingKeyPair.getPrivate(),
                        (RSAPublicKey) differentKeyPair.getPublic()
                )
        );

        assertTrue(exception.getMessage().contains("do not match"));
    }

    private KeyPair generateRsaKeyPair() throws Exception {
        return generateRsaKeyPair(2048);
    }

    private KeyPair generateRsaKeyPair(int keySize) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(keySize);
        return generator.generateKeyPair();
    }
}
