package com.affiliateos.backend.platform.exception;

import com.affiliateos.backend.identity.application.PasswordTooLongException;
import com.affiliateos.backend.identity.application.InvalidCredentialsException;
import com.affiliateos.backend.identity.application.InvalidRefreshTokenException;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.junit.jupiter.api.Assertions.*;

class ApiExceptionHandlerTests {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void handlePasswordTooLongShouldReturnBadRequest() {
        PasswordTooLongException exception =
                new PasswordTooLongException();

        ResponseEntity<ProblemDetail> response =
                handler.handlePasswordTooLong(exception);

        assertAll(
                () -> assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals("Password too long", response.getBody().getTitle()),
                () -> assertEquals(
                        "Password exceeds the maximum supported length.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "PASSWORD_TOO_LONG",
                        response.getBody().getProperties().get("code")
                )
        );
    }

    @Test
    void handleValidationFailureShouldReturnBadRequest() throws NoSuchMethodException {
        BeanPropertyBindingResult bindingResult =
                new BeanPropertyBindingResult(new Object(), "request");

        bindingResult.addError(
                new FieldError("request", "email", "Invalid email")
        );

        MethodParameter parameter = new MethodParameter(
                ApiExceptionHandlerTests.class.getDeclaredMethod(
                        "sampleMethod",
                        String.class
                ),
                0
        );

        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(parameter, bindingResult);

        ResponseEntity<ProblemDetail> response =
                handler.handleValidationFailure(exception);

        assertAll(
                () -> assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals("Validation failed", response.getBody().getTitle()),
                () -> assertEquals(
                        "One or more request fields are invalid.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "VALIDATION_FAILED",
                        response.getBody().getProperties().get("code")
                )
        );
    }

    @Test
    void handleMalformedRequestShouldReturnBadRequest() {
        HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException("Invalid JSON", null);

        ResponseEntity<ProblemDetail> response =
                handler.handleMalformedRequest(exception);

        assertAll(
                () -> assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals("Malformed request", response.getBody().getTitle()),
                () -> assertEquals(
                        "The request body is missing or contains invalid JSON.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "MALFORMED_REQUEST",
                        response.getBody().getProperties().get("code")
                )
        );
    }


    @Test
    void handleInvalidCredentialsShouldPreventCaching() {
        ResponseEntity<ProblemDetail> response =
                handler.handleInvalidCredentials(new InvalidCredentialsException());

        assertAll(
                () -> assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode()),
                () -> assertEquals("no-store", response.getHeaders().getCacheControl()),
                () -> assertEquals("no-cache", response.getHeaders().getFirst("Pragma"))
        );
    }

    @Test
    void handleInvalidRefreshTokenShouldPreventCaching() {
        ResponseEntity<ProblemDetail> response =
                handler.handleInvalidRefreshToken(new InvalidRefreshTokenException());

        assertAll(
                () -> assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode()),
                () -> assertEquals("no-store", response.getHeaders().getCacheControl()),
                () -> assertEquals("no-cache", response.getHeaders().getFirst("Pragma"))
        );
    }

    private void sampleMethod(String value) {
        // Used to provide a real MethodParameter for validation testing.
    }

}
