package com.affiliateos.backend.platform.security;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Base64;

@Component
public class DummyPasswordHash {

    private final String hash;

    public DummyPasswordHash(PasswordEncoder passwordEncoder) {
        byte[] randomBytes = new byte[32];
        new SecureRandom().nextBytes(randomBytes);

        String randomPassword = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(randomBytes);

        this.hash = passwordEncoder.encode(randomPassword);
    }

    public String getHash() {
        return hash;
    }
}
