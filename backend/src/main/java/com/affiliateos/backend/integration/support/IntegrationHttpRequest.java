package com.affiliateos.backend.integration.support;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Outbound request for {@link IntegrationHttpClient}. The URI must be HTTPS and
 * its host must be on the adapter-declared allowlist; credentials are never
 * placed in the URL.
 */
public record IntegrationHttpRequest(
        String method,
        URI uri,
        Map<String, String> headers,
        byte[] body,
        boolean idempotent
) {

    public IntegrationHttpRequest {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(uri, "uri");
        headers = headers == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(headers));
        body = body == null ? null : body.clone();
    }

    @Override
    public byte[] body() {
        return body == null ? null : body.clone();
    }
}
