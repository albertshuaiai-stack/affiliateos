package com.affiliateos.backend.ai.application;

/**
 * Internal service authentication failure (missing/invalid signature, stale
 * timestamp, replayed nonce, unknown service identity). The HTTP filter maps it
 * to a generic 401 body; no reason is leaked to the caller.
 */
public class InternalAuthException extends RuntimeException {

    public InternalAuthException() {
        super("Internal service authentication failed.");
    }
}
