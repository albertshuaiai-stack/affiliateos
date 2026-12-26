package com.affiliateos.backend.platform.database;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@EnableConfigurationProperties(SchemaCompatibilityProperties.class)
public class SchemaCompatibilityConfiguration {

    @Bean
    public SchemaCompatibilityGuard schemaCompatibilityGuard(
            JdbcTemplate jdbcTemplate,
            SchemaCompatibilityProperties properties
    ) {
        return new SchemaCompatibilityGuard(jdbcTemplate, properties);
    }
}
