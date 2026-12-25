package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class EmailVerificationResendServiceTests {

    private EmailVerificationResendRateLimiter rateLimiter;
    private EmailVerificationResendWorker resendWorker;
    private EmailVerificationResendService service;

    @BeforeEach
    void setUp() {
        rateLimiter = mock(EmailVerificationResendRateLimiter.class);
        resendWorker = mock(EmailVerificationResendWorker.class);

        service = new EmailVerificationResendService(
                rateLimiter,
                resendWorker
        );
    }

    @Test
    void shouldConsumeBothQuotasAndInvokeWorkerWhenBothAreAllowed() {
        when(rateLimiter.tryConsumeEmail("founder@example.com"))
                .thenReturn(true);
        when(rateLimiter.tryConsumeIp("198.51.100.10"))
                .thenReturn(true);

        service.resendVerification(
                " Founder@Example.COM ",
                " 198.51.100.10 "
        );

        verify(rateLimiter).tryConsumeEmail("founder@example.com");
        verify(rateLimiter).tryConsumeIp("198.51.100.10");
        verify(resendWorker).resendForPendingAccount(
                "founder@example.com"
        );
    }

    @Test
    void shouldConsumeIpQuotaEvenWhenEmailQuotaIsDenied() {
        when(rateLimiter.tryConsumeEmail("founder@example.com"))
                .thenReturn(false);
        when(rateLimiter.tryConsumeIp("198.51.100.10"))
                .thenReturn(true);

        service.resendVerification(
                "founder@example.com",
                "198.51.100.10"
        );

        verify(rateLimiter).tryConsumeEmail("founder@example.com");
        verify(rateLimiter).tryConsumeIp("198.51.100.10");
        verifyNoInteractions(resendWorker);
    }

    @Test
    void shouldNotInvokeWorkerWhenIpQuotaIsDenied() {
        when(rateLimiter.tryConsumeEmail("founder@example.com"))
                .thenReturn(true);
        when(rateLimiter.tryConsumeIp("198.51.100.10"))
                .thenReturn(false);

        service.resendVerification(
                "founder@example.com",
                "198.51.100.10"
        );

        verify(rateLimiter).tryConsumeEmail("founder@example.com");
        verify(rateLimiter).tryConsumeIp("198.51.100.10");
        verifyNoInteractions(resendWorker);
    }

    @Test
    void shouldNotInvokeWorkerWhenBothQuotasAreDenied() {
        when(rateLimiter.tryConsumeEmail("founder@example.com"))
                .thenReturn(false);
        when(rateLimiter.tryConsumeIp("198.51.100.10"))
                .thenReturn(false);

        service.resendVerification(
                "founder@example.com",
                "198.51.100.10"
        );

        verify(rateLimiter).tryConsumeEmail("founder@example.com");
        verify(rateLimiter).tryConsumeIp("198.51.100.10");
        verifyNoInteractions(resendWorker);
    }

    @Test
    void shouldFailClosedWhenEmailRateLimiterFails() {
        RuntimeException redisFailure =
                new IllegalStateException("Redis unavailable");

        when(rateLimiter.tryConsumeEmail("founder@example.com"))
                .thenThrow(redisFailure);

        EmailVerificationResendRateLimitUnavailableException exception =
                assertThrows(
                        EmailVerificationResendRateLimitUnavailableException.class,
                        () -> service.resendVerification(
                                "founder@example.com",
                                "198.51.100.10"
                        )
                );

        assertSame(redisFailure, exception.getCause());
        verifyNoInteractions(resendWorker);
    }

    @Test
    void shouldFailClosedWhenIpRateLimiterFails() {
        RuntimeException redisFailure =
                new IllegalStateException("Redis unavailable");

        when(rateLimiter.tryConsumeEmail("founder@example.com"))
                .thenReturn(true);

        when(rateLimiter.tryConsumeIp("198.51.100.10"))
                .thenThrow(redisFailure);

        EmailVerificationResendRateLimitUnavailableException exception =
                assertThrows(
                        EmailVerificationResendRateLimitUnavailableException.class,
                        () -> service.resendVerification(
                                "founder@example.com",
                                "198.51.100.10"
                        )
                );

        assertSame(redisFailure, exception.getCause());
        verifyNoInteractions(resendWorker);
    }

    @Test
    void shouldNotWrapWorkerFailuresAsRateLimiterFailures() {
        RuntimeException databaseFailure =
                new IllegalStateException("Database unavailable");

        when(rateLimiter.tryConsumeEmail("founder@example.com"))
                .thenReturn(true);
        when(rateLimiter.tryConsumeIp("198.51.100.10"))
                .thenReturn(true);

        doThrow(databaseFailure)
                .when(resendWorker)
                .resendForPendingAccount("founder@example.com");

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> service.resendVerification(
                        "founder@example.com",
                        "198.51.100.10"
                )
        );

        assertSame(databaseFailure, exception);
    }

    @Test
    void shouldRejectBlankEmailBeforeConsumingAnyQuota() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.resendVerification(
                        "   ",
                        "198.51.100.10"
                )
        );

        verifyNoInteractions(rateLimiter, resendWorker);
    }

    @Test
    void shouldRejectBlankIpBeforeConsumingAnyQuota() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.resendVerification(
                        "founder@example.com",
                        "   "
                )
        );

        verifyNoInteractions(rateLimiter, resendWorker);
    }
}
