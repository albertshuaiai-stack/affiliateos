package com.affiliateos.backend.identity.application;

/**
 * Provider abstraction for delivering a fully composed email message.
 *
 * Implementations must not receive or manage outbox persistence,
 * claim ownership, encryption keys, or business payloads.
 */
@FunctionalInterface
public interface EmailProvider {

    EmailDeliveryResult send(EmailMessage message);
}
