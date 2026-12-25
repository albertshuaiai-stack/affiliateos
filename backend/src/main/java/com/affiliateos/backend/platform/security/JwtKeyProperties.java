package com.affiliateos.backend.platform.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Objects;

@ConfigurationProperties(prefix = "affiliateos.security.jwt")
public class JwtKeyProperties {

    private String privateKeyPath = ".secrets/jwt-private.pem";

    private String publicKeyPath = ".secrets/jwt-public.pem";

    public String getPrivateKeyPath() {
        return privateKeyPath;
    }

    public void setPrivateKeyPath(String privateKeyPath) {
        this.privateKeyPath = requireNonBlank(
                privateKeyPath,
                "JWT private key path"
        );
    }

    public String getPublicKeyPath() {
        return publicKeyPath;
    }

    public void setPublicKeyPath(String publicKeyPath) {
        this.publicKeyPath = requireNonBlank(
                publicKeyPath,
                "JWT public key path"
        );
    }

    private static String requireNonBlank(String value, String description) {
        Objects.requireNonNull(value, description + " cannot be null");

        if (value.isBlank()) {
            throw new IllegalArgumentException(
                    description + " cannot be blank"
            );
        }

        return value;
    }
}
