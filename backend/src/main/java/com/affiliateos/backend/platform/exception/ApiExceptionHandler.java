package com.affiliateos.backend.platform.exception;

import com.affiliateos.backend.identity.application.EmailAlreadyRegisteredException;
import com.affiliateos.backend.identity.application.InvalidCredentialsException;
import com.affiliateos.backend.identity.application.InvalidRefreshTokenException;
import com.affiliateos.backend.identity.application.PasswordTooLongException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidationFailure(
            MethodArgumentNotValidException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "One or more request fields are invalid."
        );

        problem.setTitle("Validation failed");
        problem.setProperty("code", "VALIDATION_FAILED");

        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleMalformedRequest(
            HttpMessageNotReadableException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The request body is missing or contains invalid JSON."
        );

        problem.setTitle("Malformed request");
        problem.setProperty("code", "MALFORMED_REQUEST");

        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateEmail(
            EmailAlreadyRegisteredException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );

        problem.setTitle("Email already registered");
        problem.setProperty("code", "EMAIL_ALREADY_REGISTERED");

        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(PasswordTooLongException.class)
    public ResponseEntity<ProblemDetail> handlePasswordTooLong(
            PasswordTooLongException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Password exceeds the maximum supported length."
        );

        problem.setTitle("Password too long");
        problem.setProperty("code", "PASSWORD_TOO_LONG");

        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ProblemDetail> handleInvalidCredentials(
            InvalidCredentialsException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                "Invalid email or password."
        );

        problem.setTitle("Authentication failed");
        problem.setProperty("code", "INVALID_CREDENTIALS");

        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(problem);
    }


    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<ProblemDetail> handleInvalidRefreshToken(
            InvalidRefreshTokenException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                "Refresh token is invalid or expired."
        );

        problem.setTitle("Refresh token rejected");
        problem.setProperty("code", "INVALID_REFRESH_TOKEN");

        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(problem);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleDataConflict(
            DataIntegrityViolationException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "The request conflicts with existing data."
        );

        problem.setTitle("Data conflict");
        problem.setProperty("code", "DATA_CONFLICT");

        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }


}
