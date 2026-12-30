package com.affiliateos.backend.platform.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ErrorCodeCarrierHandlerTests {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void shouldMapCarrierToProblemDetailWithCodePropertiesAndNoStore() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpectedException(
                new TestCarrierException(
                        HttpStatus.CONFLICT,
                        "AFFILIATE_STATE",
                        "Custom conflict title",
                        Map.of("field", "value"),
                        "Resource is not active."
                ));

        assertEquals(409, response.getStatusCode().value());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals("AFFILIATE_STATE", body.getProperties().get("code"));
        assertEquals("Custom conflict title", body.getTitle());
        assertEquals("Resource is not active.", body.getDetail());
        assertEquals("value", body.getProperties().get("field"));
        assertNull(body.getInstance());
        assertEquals("no-store", response.getHeaders().getFirst("Cache-Control"));
        assertEquals("no-cache", response.getHeaders().getFirst("Pragma"));
    }

    @Test
    void shouldDefaultTitleToStatusReasonPhrase() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpectedException(
                new TestCarrierException(HttpStatus.FORBIDDEN, "SOME_CODE", null, Map.of(), null));

        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals("Forbidden", body.getTitle());
        assertEquals("The request could not be processed.", body.getDetail());
        assertEquals("SOME_CODE", body.getProperties().get("code"));
    }

    @Test
    void shouldNotAllowPropertiesToOverrideCode() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpectedException(
                new TestCarrierException(HttpStatus.BAD_REQUEST, "REAL_CODE", null,
                        Map.of("code", "EVIL", "ok", "yes"), "Bad input."));

        assertEquals("REAL_CODE", response.getBody().getProperties().get("code"));
        assertEquals("yes", response.getBody().getProperties().get("ok"));
    }

    @Test
    void shouldFallBackToInternalErrorWhenStatusIsMissing() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpectedException(
                new TestCarrierException(null, "BROKEN", null, Map.of(), "oops"));

        assertEquals(500, response.getStatusCode().value());
        assertEquals("INTERNAL_SERVER_ERROR", response.getBody().getProperties().get("code"));
    }

    private static final class TestCarrierException extends RuntimeException implements ErrorCodeCarrier {

        private final HttpStatusCode status;
        private final String code;
        private final String title;
        private final Map<String, Object> properties;

        TestCarrierException(
                HttpStatusCode status,
                String code,
                String title,
                Map<String, Object> properties,
                String message
        ) {
            super(message);
            this.status = status;
            this.code = code;
            this.title = title;
            this.properties = properties;
        }

        @Override
        public String code() {
            return code;
        }

        @Override
        public HttpStatusCode status() {
            return status;
        }

        @Override
        public String title() {
            return title;
        }

        @Override
        public Map<String, Object> properties() {
            return properties;
        }
    }

    @Test
    void shouldIgnoreReservedKeysAndNonScalarProperties() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpectedException(
                new TestCarrierException(HttpStatus.CONFLICT, "REAL_CODE", "Real title",
                        Map.of(
                                "instance", "evil-instance",
                                "title", "evil-title",
                                "detail", "evil-detail",
                                "status", 999,
                                "type", "evil-type",
                                "nested", Map.of("a", "b"),
                                "list", java.util.List.of("x"),
                                "ok", "kept"
                        ), "Conflict detail."));

        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals("REAL_CODE", body.getProperties().get("code"));
        assertEquals("Real title", body.getTitle());
        assertEquals("Conflict detail.", body.getDetail());
        assertEquals("kept", body.getProperties().get("ok"));
        assertNull(body.getInstance());
        assertFalse(body.getProperties().containsKey("instance"));
        assertFalse(body.getProperties().containsKey("nested"));
        assertFalse(body.getProperties().containsKey("list"));
        assertEquals(409, body.getStatus());
        assertEquals("Conflict detail.", body.getDetail());
    }
}
