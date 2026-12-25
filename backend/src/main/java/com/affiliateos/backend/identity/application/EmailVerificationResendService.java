package com.affiliateos.backend.identity.application;

import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Objects;

@Service
public class EmailVerificationResendService {

    private final EmailVerificationResendRateLimiter rateLimiter;
    private final EmailVerificationResendWorker resendWorker;

    public EmailVerificationResendService(
            EmailVerificationResendRateLimiter rateLimiter,
            EmailVerificationResendWorker resendWorker
    ) {
        this.rateLimiter = Objects.requireNonNull(rateLimiter);
        this.resendWorker = Objects.requireNonNull(resendWorker);
    }

    public void resendVerification(
            String email,
            String ipAddress
    ) {
        String normalizedEmail = normalizeEmail(email);
        String normalizedIp = normalizeIp(ipAddress);

        final boolean emailAllowed;
        final boolean ipAllowed;

        try {
            /*
             * Always consume both independent quotas.
             * An email quota denial must not skip IP quota consumption.
             */
            emailAllowed = rateLimiter.tryConsumeEmail(normalizedEmail);
            ipAllowed = rateLimiter.tryConsumeIp(normalizedIp);

        } catch (RuntimeException exception) {
            throw new EmailVerificationResendRateLimitUnavailableException(
                    exception
            );
        }

        if (!emailAllowed || !ipAllowed) {
            return;
        }

        /*
         * Intentionally outside the rate limiter exception boundary.
         * Database and worker failures must not be mislabeled as Redis failures.
         */
        resendWorker.resendForPendingAccount(normalizedEmail);
    }

    private static String normalizeEmail(String email) {
        Objects.requireNonNull(email, "Email cannot be null");

        String normalized = email.trim().toLowerCase(Locale.ROOT);

        if (normalized.isBlank()) {
            throw new IllegalArgumentException("Email cannot be blank");
        }

        return normalized;
    }

    private static String normalizeIp(String ipAddress) {
        Objects.requireNonNull(ipAddress, "IP address cannot be null");

        String normalized = ipAddress.trim();

        if (normalized.isBlank()) {
            throw new IllegalArgumentException("IP address cannot be blank");
        }

        return normalized;
    }
}
