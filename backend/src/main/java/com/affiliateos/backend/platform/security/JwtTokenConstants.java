package com.affiliateos.backend.platform.security;

public final class JwtTokenConstants {

    public static final String ISSUER = "affiliateos";

    public static final String AUDIENCE = "affiliateos-api";

    public static final String ACCESS_TOKEN_TYPE = "access";

    private JwtTokenConstants() {
        throw new UnsupportedOperationException(
                "Utility class cannot be instantiated."
        );
    }
}
