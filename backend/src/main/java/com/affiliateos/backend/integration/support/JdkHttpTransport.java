package com.affiliateos.backend.integration.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Production transport based on the JDK HTTP client: strict TLS (default
 * SSLContext, hostname verification on), no redirect following, per-request
 * read timeout and a bounded response body. Never logs URLs, bodies or
 * headers.
 */
public class JdkHttpTransport implements HttpTransport {

    @Override
    public IntegrationHttpResponse send(
            IntegrationHttpRequest request,
            int connectTimeoutMs,
            int readTimeoutMs,
            int maxResponseBytes
    ) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        HttpRequest.Builder builder = HttpRequest.newBuilder(request.uri())
                .timeout(Duration.ofMillis(readTimeoutMs))
                .method(
                        request.method(),
                        request.body() == null
                                ? HttpRequest.BodyPublishers.noBody()
                                : HttpRequest.BodyPublishers.ofByteArray(request.body())
                );
        request.headers().forEach(builder::header);

        try {
            HttpResponse<InputStream> response = client.send(
                    builder.build(),
                    HttpResponse.BodyHandlers.ofInputStream()
            );
            try (InputStream in = response.body()) {
                byte[] body = readBounded(in, maxResponseBytes);
                Map<String, List<String>> headers = new LinkedHashMap<>(response.headers().map());
                return new IntegrationHttpResponse(response.statusCode(), headers, body);
            }
        } catch (HttpTimeoutException exception) {
            throw new IntegrationHttpException("TIMEOUT", "Upstream request timed out", exception);
        } catch (IOException exception) {
            throw new IntegrationHttpException("NETWORK", "Upstream request failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IntegrationHttpException("NETWORK", "Upstream request interrupted", exception);
        }
    }

    private static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IntegrationHttpException(
                        "RESPONSE_TOO_LARGE",
                        "Upstream response exceeds the configured size limit"
                );
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
