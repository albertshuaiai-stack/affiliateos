package com.affiliateos.backend.platform.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;

public class AccessTokenValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error INVALID_TOKEN = new OAuth2Error(
            "invalid_token",
            "The JWT does not satisfy the access token requirements.",
            null
    );

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {

        Object issuer = jwt.getClaims().get("iss");

        if (!JwtTokenConstants.ISSUER.equals(issuer)) {
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }

        Object tokenType = jwt.getClaims().get("token_type");

        if (!JwtTokenConstants.ACCESS_TOKEN_TYPE.equals(tokenType)) {
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }

        Object audience = jwt.getClaims().get("aud");

        boolean validAudience =
                audience instanceof String value
                        && JwtTokenConstants.AUDIENCE.equals(value);

        if (audience instanceof Collection<?> audiences) {
            validAudience = audiences.contains(
                    JwtTokenConstants.AUDIENCE
            );
        }

        if (!validAudience) {
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }

        return OAuth2TokenValidatorResult.success();
    }
}
