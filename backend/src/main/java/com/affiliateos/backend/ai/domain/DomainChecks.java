package com.affiliateos.backend.ai.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Small validation helpers shared by the AI domain entities. */
final class DomainChecks {

    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-f]{64}$");

    private DomainChecks() {
    }

    static UUID requireId(UUID value, String name) {
        return Objects.requireNonNull(value, name + " cannot be null");
    }

    static String requireText(String value, int maxLength, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(name + " cannot be blank");
        }
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(name + " exceeds " + maxLength + " characters");
        }
        return value;
    }

    static String optionalText(String value, int maxLength, String name) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(name + " exceeds " + maxLength + " characters");
        }
        return value;
    }

    static String requireHex64(String value, String name) {
        if (value == null || !SHA256_HEX.matcher(value).matches()) {
            throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hex digest");
        }
        return value;
    }

    static int requireRange(int value, int min, int max, String name) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    static BigDecimal requireNonNegative(BigDecimal value, String name) {
        if (value != null && value.signum() < 0) {
            throw new IllegalArgumentException(name + " cannot be negative");
        }
        return value;
    }
}
