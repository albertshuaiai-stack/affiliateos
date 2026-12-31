package com.affiliateos.backend.platform.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {

    @Bean
    public SecurityFilterChain applicationSecurityFilterChain(
            HttpSecurity http,
            ApiSecurityErrorHandler apiSecurityErrorHandler
    ) throws Exception {

        http
            .csrf(AbstractHttpConfigurer::disable)

            .formLogin(AbstractHttpConfigurer::disable)

            .httpBasic(AbstractHttpConfigurer::disable)

            .sessionManagement(session ->
                session.sessionCreationPolicy(
                    SessionCreationPolicy.STATELESS
                )
            )

            .exceptionHandling(exception -> exception
                .authenticationEntryPoint(apiSecurityErrorHandler)
                .accessDeniedHandler(apiSecurityErrorHandler)
            )

            .authorizeHttpRequests(authorize -> authorize

                .requestMatchers(
                    HttpMethod.POST,
                    "/api/v1/auth/register",
                    "/api/v1/auth/login",
                    "/api/v1/auth/refresh",
                    "/api/v1/auth/logout",
                    "/api/v1/auth/verify-email",
                    "/api/v1/auth/resend-verification"
                ).permitAll()

                .requestMatchers(
                    HttpMethod.GET,
                    "/api/v1/system/status"
                ).permitAll()

                .requestMatchers(
                    "/api/v1/integrations/ads-front/**"
                ).permitAll()

                // 4.8.4 machine interface: authenticated by the ai internal HMAC filter (no JWT).
                .requestMatchers(
                    "/internal/v1/**"
                ).permitAll()

                .requestMatchers(
                    "/api/v1/webhooks/affiliate/**"
                ).permitAll()

                .requestMatchers(
                    "/api/v1/integrations/google-ads/**"
                ).permitAll()

                .requestMatchers(
                    HttpMethod.GET,
                    "/api/v1/t/**"
                ).permitAll()

                .requestMatchers(
                    HttpMethod.GET,
                    "/actuator/health",
                    "/actuator/health/**"
                ).permitAll()

                .anyRequest().authenticated()
            )

            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> {})
                .authenticationEntryPoint(apiSecurityErrorHandler)
                .accessDeniedHandler(apiSecurityErrorHandler)
            );

        return http.build();
    }
}
