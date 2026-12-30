package com.affiliateos.backend.integration.support;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

@Configuration(proxyBeanMethods = false)
public class IntegrationHttpConfiguration {

    @Bean
    public HttpTransport integrationHttpTransport() {
        return new JdkHttpTransport();
    }

    @Bean
    public HostResolver integrationHostResolver() {
        return host -> {
            try {
                InetAddress[] resolved = InetAddress.getAllByName(host);
                return Arrays.asList(resolved);
            } catch (UnknownHostException exception) {
                throw exception;
            }
        };
    }

    @Bean
    public Sleeper integrationHttpSleeper() {
        return duration -> {
            try {
                Thread.sleep(duration.toMillis());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IntegrationHttpException(
                        "NETWORK",
                        "Retry backoff interrupted",
                        exception
                );
            }
        };
    }

    @Bean
    public IntegrationHttpClient integrationHttpClient(
            HttpTransport transport,
            Clock clock,
            Sleeper sleeper,
            HostResolver hostResolver
    ) {
        return new IntegrationHttpClient(transport, clock, sleeper, hostResolver);
    }
}
