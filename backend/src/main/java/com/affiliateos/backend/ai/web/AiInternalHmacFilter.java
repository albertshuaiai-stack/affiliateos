package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AiInternalAuthService;
import com.affiliateos.backend.ai.application.AiInternalProperties;
import com.affiliateos.backend.ai.application.InternalAuthException;

import tools.jackson.databind.json.JsonMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Server-side HMAC guard for /internal/v1/** (Python -> Java). Validates the
 * signed headers, timestamp window and single-use nonce before the request is
 * routed; the body is buffered once and replayed to the controller. Every
 * response on this surface is Cache-Control: no-store. Failures are generic
 * ProblemDetail JSON with no internals.
 */
public class AiInternalHmacFilter extends OncePerRequestFilter {

    private final AiInternalAuthService authService;
    private final AiInternalProperties properties;
    private final JsonMapper jsonMapper;

    public AiInternalHmacFilter(
            AiInternalAuthService authService, AiInternalProperties properties, JsonMapper jsonMapper) {
        this.authService = authService;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/internal/v1/")) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader("Cache-Control", "no-store");
        if (!properties.isEnabled()) {
            // Fail-closed (P2-2): the internal surface only exists when explicitly enabled.
            // This filter is registered unconditionally so that the permitAll rule can never
            // expose a future /internal/v1/** mapping in a disabled deployment.
            writeProblem(response, path, 404, "NOT_FOUND", "Not found", "The requested resource was not found.");
            return;
        }
        byte[] body;
        try {
            body = readBoundedBody(request, properties.getMaxBodyBytes());
        } catch (BodyTooLargeException exception) {
            writeProblem(response, path, 413, "PAYLOAD_TOO_LARGE", "Payload too large", "Payload too large");
            return;
        }
        if (body == null) {
            writeProblem(response, path, 400, "MALFORMED_REQUEST", "Malformed request", "Unable to read request body.");
            return;
        }
        try {
            String serviceId = authService.verify(
                    request.getHeader("X-AO-Service-Id"),
                    request.getHeader("X-AO-Timestamp"),
                    request.getHeader("X-AO-Nonce"),
                    request.getHeader("X-AO-Signature"),
                    request.getMethod(),
                    path,
                    body);
            request.setAttribute("ai.internal.serviceId", serviceId);
            chain.doFilter(new CachedBodyRequest(request, body), response);
        } catch (InternalAuthException exception) {
            writeProblem(response, path, 401, "INTERNAL_AUTH_FAILED",
                    "Internal authentication failed", "Internal service authentication failed.");
        }
    }

    private byte[] readBoundedBody(HttpServletRequest request, long maxBytes) throws IOException {
        long limit = Math.max(1L, maxBytes);
        byte[] data = request.getInputStream().readNBytes((int) Math.min(Integer.MAX_VALUE - 8, limit + 1));
        if (data.length > limit) {
            throw new BodyTooLargeException();
        }
        return data;
    }

    private void writeProblem(
            HttpServletResponse response, String path, int status, String code, String title, String detail)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setHeader("Cache-Control", "no-store");
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", title);
        problem.put("status", status);
        problem.put("detail", detail);
        problem.put("instance", path);
        problem.put("code", code);
        response.getOutputStream().write(jsonMapper.writeValueAsBytes(problem));
    }

    private static final class BodyTooLargeException extends IOException {
        private BodyTooLargeException() {
            super("body too large");
        }
    }

    /** Buffered request replay so the controller can read the already verified body. */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return input.read();
                }

                @Override
                public int read(byte[] buffer, int offset, int length) {
                    return input.read(buffer, offset, length);
                }

                @Override
                public boolean isFinished() {
                    return input.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    // Synchronous replay only.
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
