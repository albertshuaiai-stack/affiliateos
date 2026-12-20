package com.affiliateos.backend.platform.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

@Configuration
public class JwtKeyConfiguration {

    private static final String KEY_ID = "affiliateos-local-2026";

    private final RSAPrivateKey privateKey;
    private final RSAPublicKey publicKey;

    public JwtKeyConfiguration() {
        try {
            String privatePath = System.getenv().getOrDefault(
                    "AFFILIATEOS_JWT_PRIVATE_KEY_PATH",
                    " .secrets/jwt-private.pem".trim()
            );

            String publicPath = System.getenv().getOrDefault(
                    "AFFILIATEOS_JWT_PUBLIC_KEY_PATH",
                    " .secrets/jwt-public.pem".trim()
            );

            KeyFactory keyFactory = KeyFactory.getInstance("RSA");

            String privatePem = Files.readString(Path.of(privatePath));
            String publicPem = Files.readString(Path.of(publicPath));

            byte[] privateBytes = Base64.getDecoder().decode(
                    privatePem
                            .replace("-----BEGIN PRIVATE KEY-----", "")
                            .replace("-----END PRIVATE KEY-----", "")
                            .replaceAll("\\s", "")
            );

            byte[] publicBytes = Base64.getDecoder().decode(
                    publicPem
                            .replace("-----BEGIN PUBLIC KEY-----", "")
                            .replace("-----END PUBLIC KEY-----", "")
                            .replaceAll("\\s", "")
            );

            this.privateKey = (RSAPrivateKey) keyFactory.generatePrivate(
                    new PKCS8EncodedKeySpec(privateBytes)
            );

            this.publicKey = (RSAPublicKey) keyFactory.generatePublic(
                    new X509EncodedKeySpec(publicBytes)
            );

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Unable to load AffiliateOS JWT RSA keys.",
                    exception
            );
        }
    }

    @Bean
    public JwtEncoder jwtEncoder() {
        RSAKey rsaKey = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(KEY_ID)
                .build();

        JWKSource<SecurityContext> jwkSource =
                new ImmutableJWKSet<>(new JWKSet(rsaKey));

        return new NimbusJwtEncoder(jwkSource);
    }

    @Bean
    public JwtDecoder jwtDecoder() {
        return NimbusJwtDecoder
                .withPublicKey(publicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
    }
}
