package com.affiliateos.backend.platform.database;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Objects;

@ConfigurationProperties(prefix = "affiliateos.schema-compatibility")
public class SchemaCompatibilityProperties {

    private String minimumVersion;

    private String maximumVersion;

    public String getMinimumVersion() {
        return minimumVersion;
    }

    public void setMinimumVersion(String minimumVersion) {
        this.minimumVersion = requireNonBlank(
                minimumVersion,
                "Schema minimum version"
        );
    }

    public String getMaximumVersion() {
        return maximumVersion;
    }

    public void setMaximumVersion(String maximumVersion) {
        this.maximumVersion = requireNonBlank(
                maximumVersion,
                "Schema maximum version"
        );
    }

    private static String requireNonBlank(
            String value,
            String description
    ) {
        Objects.requireNonNull(value, description + " cannot be null");

        if (value.isBlank()) {
            throw new IllegalArgumentException(
                    description + " cannot be blank"
            );
        }

        return value.trim();
    }
}
