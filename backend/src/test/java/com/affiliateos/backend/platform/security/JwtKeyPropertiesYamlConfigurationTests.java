package com.affiliateos.backend.platform.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtKeyPropertiesYamlConfigurationTests {

    @TempDir
    Path tempDir;

    private final YamlPropertySourceLoader yamlLoader =
            new YamlPropertySourceLoader();

    private ApplicationContextRunner contextRunner(
            Map<String, Object> environmentVariables
    ) {
        return new ApplicationContextRunner()
                .withUserConfiguration(TestConfiguration.class)
                .withInitializer(context -> {
                    try {
                        List<PropertySource<?>> yamlPropertySources =
                                yamlLoader.load(
                                        "mainApplicationYaml",
                                        new FileSystemResource(
                                                "src/main/resources/application.yaml"
                                        )
                                );

                        yamlPropertySources.forEach(
                                context.getEnvironment()
                                        .getPropertySources()::addLast
                        );

                        // Keep real machine environment variables out of these tests.
                        context.getEnvironment()
                                .getPropertySources()
                                .remove("systemEnvironment");
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }

                    context.getEnvironment()
                            .getPropertySources()
                            .addFirst(
                                    new SystemEnvironmentPropertySource(
                                            "testEnvironmentVariables",
                                            environmentVariables
                                    )
                            );
                });
    }

    @Test
    void shouldLoadDefaultJwtKeyPathsFromMainApplicationYaml() {
        contextRunner(Map.of())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(JwtKeyProperties.class);

                    JwtKeyProperties properties =
                            context.getBean(JwtKeyProperties.class);

                    assertThat(properties.getPrivateKeyPath())
                            .isEqualTo(".secrets/jwt-private.pem");

                    assertThat(properties.getPublicKeyPath())
                            .isEqualTo(".secrets/jwt-public.pem");
                });
    }

    @Test
    void shouldApplyEnvironmentVariableOverridesFromMainApplicationYaml() {
        Map<String, Object> variables = new HashMap<>();

        variables.put(
                "AFFILIATEOS_JWT_PRIVATE_KEY_PATH",
                "/run/secrets/jwt-private.pem"
        );
        variables.put(
                "AFFILIATEOS_JWT_PUBLIC_KEY_PATH",
                "/run/secrets/jwt-public.pem"
        );

        contextRunner(variables)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    JwtKeyProperties properties =
                            context.getBean(JwtKeyProperties.class);

                    assertThat(properties.getPrivateKeyPath())
                            .isEqualTo("/run/secrets/jwt-private.pem");

                    assertThat(properties.getPublicKeyPath())
                            .isEqualTo("/run/secrets/jwt-public.pem");
                });
    }

    @Test
    void shouldRejectBlankJwtKeyPaths() {
        Map<String, Object> variables = new HashMap<>();

        variables.put("AFFILIATEOS_JWT_PRIVATE_KEY_PATH", " ");

        contextRunner(variables)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining(
                                    "JWT private key path cannot be blank"
                            );
                });
    }

    @Test
    void shouldLoadKeysFromEnvironmentVariableOverridePaths() throws Exception {
        KeyPair keyPair = generateRsaKeyPair();

        Path privateKeyPath = tempDir.resolve("override-private.pem");
        Path publicKeyPath = tempDir.resolve("override-public.pem");

        writePrivateKey(privateKeyPath, keyPair);
        writePublicKey(publicKeyPath, keyPair);

        Map<String, Object> variables = new HashMap<>();
        variables.put(
                "AFFILIATEOS_JWT_PRIVATE_KEY_PATH",
                privateKeyPath.toString()
        );
        variables.put(
                "AFFILIATEOS_JWT_PUBLIC_KEY_PATH",
                publicKeyPath.toString()
        );

        contextRunner(variables)
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    JwtKeyProperties properties =
                            context.getBean(JwtKeyProperties.class);

                    assertThat(properties.getPrivateKeyPath())
                            .isEqualTo(privateKeyPath.toString());

                    assertThat(properties.getPublicKeyPath())
                            .isEqualTo(publicKeyPath.toString());

                    assertThat(
                            new JwtKeyConfiguration(properties)
                    ).isNotNull();
                });
    }

    @Test
    void shouldRejectMissingPrivateKeyFile() throws Exception {
        KeyPair keyPair = generateRsaKeyPair();

        Path missingPrivateKeyPath =
                tempDir.resolve("missing-private.pem");
        Path publicKeyPath = tempDir.resolve("public.pem");

        writePublicKey(publicKeyPath, keyPair);

        JwtKeyProperties properties = properties(
                missingPrivateKeyPath,
                publicKeyPath
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new JwtKeyConfiguration(properties)
        );

        assertThat(exception)
                .hasMessageContaining("Unable to load AffiliateOS JWT RSA keys.");
    }

    @Test
    void shouldRejectMissingPublicKeyFile() throws Exception {
        KeyPair keyPair = generateRsaKeyPair();

        Path privateKeyPath = tempDir.resolve("private.pem");
        Path missingPublicKeyPath =
                tempDir.resolve("missing-public.pem");

        writePrivateKey(privateKeyPath, keyPair);

        JwtKeyProperties properties = properties(
                privateKeyPath,
                missingPublicKeyPath
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new JwtKeyConfiguration(properties)
        );

        assertThat(exception)
                .hasMessageContaining("Unable to load AffiliateOS JWT RSA keys.");
    }

    @Test
    void shouldRejectMismatchedKeyFiles() throws Exception {
        KeyPair privateKeyPair = generateRsaKeyPair();
        KeyPair differentPublicKeyPair = generateRsaKeyPair();

        Path privateKeyPath = tempDir.resolve("private.pem");
        Path publicKeyPath = tempDir.resolve("different-public.pem");

        writePrivateKey(privateKeyPath, privateKeyPair);
        writePublicKey(publicKeyPath, differentPublicKeyPair);

        JwtKeyProperties properties = properties(
                privateKeyPath,
                publicKeyPath
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new JwtKeyConfiguration(properties)
        );

        assertThat(exception)
                .hasMessageContaining("do not match");
    }

    private JwtKeyProperties properties(
            Path privateKeyPath,
            Path publicKeyPath
    ) {
        JwtKeyProperties properties = new JwtKeyProperties();
        properties.setPrivateKeyPath(privateKeyPath.toString());
        properties.setPublicKeyPath(publicKeyPath.toString());
        return properties;
    }

    private KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private void writePrivateKey(
            Path path,
            KeyPair keyPair
    ) throws IOException {
        RSAPrivateKey privateKey =
                (RSAPrivateKey) keyPair.getPrivate();

        writePem(
                path,
                "PRIVATE KEY",
                privateKey.getEncoded()
        );
    }

    private void writePublicKey(
            Path path,
            KeyPair keyPair
    ) throws IOException {
        RSAPublicKey publicKey =
                (RSAPublicKey) keyPair.getPublic();

        writePem(
                path,
                "PUBLIC KEY",
                publicKey.getEncoded()
        );
    }

    private void writePem(
            Path path,
            String type,
            byte[] encodedKey
    ) throws IOException {
        String pem = "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'})
                        .encodeToString(encodedKey)
                + "\n-----END " + type + "-----\n";

        Files.writeString(path, pem);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(JwtKeyProperties.class)
    static class TestConfiguration {
    }
}
