package com.affiliateos.backend.platform.exception;

import com.affiliateos.backend.identity.application.PasswordTooLongException;
import com.affiliateos.backend.identity.application.EmailVerificationResendRateLimitUnavailableException;
import com.affiliateos.backend.identity.application.EmailAlreadyRegisteredException;
import com.affiliateos.backend.identity.application.InvalidEmailVerificationTokenException;
import com.affiliateos.backend.identity.application.InvalidCredentialsException;
import com.affiliateos.backend.identity.application.InvalidRefreshTokenException;
import com.affiliateos.backend.identity.web.RegistrationAcceptedResponse;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException.Reason;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMembershipOperationException;
import com.affiliateos.backend.membership.application.InvalidWorkspaceRoleException;
import com.affiliateos.backend.membership.application.LastWorkspaceOwnerProtectionException;
import com.affiliateos.backend.membership.application.MemberRolesRequiredException;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationAlreadyPendingException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationNotAvailableException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationNotFoundException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationNotPendingException;
import com.affiliateos.backend.membership.application.WorkspaceMemberNotFoundException;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.junit.jupiter.api.Assertions.*;

class ApiExceptionHandlerTests {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();


    @Test
    void handleEmailVerificationRateLimitUnavailableShouldReturnGenericServiceUnavailable() {
        EmailVerificationResendRateLimitUnavailableException exception =
                new EmailVerificationResendRateLimitUnavailableException(
                        new RuntimeException("redis.internal.example.com secret-detail")
                );

        ResponseEntity<ProblemDetail> response =
                handler.handleEmailVerificationRateLimitUnavailable(exception);

        assertNoStore(response);

        assertAll(
                () -> assertEquals(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        response.getStatusCode()
                ),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        "Service temporarily unavailable",
                        response.getBody().getTitle()
                ),
                () -> assertEquals(
                        "The service is temporarily unavailable. Please try again later.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "RATE_LIMIT_SERVICE_UNAVAILABLE",
                        response.getBody().getProperties().get("code")
                ),
                () -> assertFalse(
                        response.getBody().getDetail().contains("redis.internal.example.com")
                ),
                () -> assertFalse(
                        response.getBody().getDetail().contains("secret-detail")
                )
        );
    }

    @Test
    void handlePasswordTooLongShouldReturnBadRequest() {
        PasswordTooLongException exception =
                new PasswordTooLongException();

        ResponseEntity<ProblemDetail> response =
                handler.handlePasswordTooLong(exception);

        assertNoStore(response);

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

        assertNoStore(response);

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

        assertNoStore(response);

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


    @Test
    void handleDuplicateEmailShouldReturnGenericAcceptedResponse() {
        ResponseEntity<?> response =
                handler.handleDuplicateEmail(
                        new EmailAlreadyRegisteredException("existing@example.com")
                );

        assertNoStore(response);

        assertAll(
                () -> assertEquals(HttpStatus.ACCEPTED, response.getStatusCode()),
                () -> assertEquals(
                        RegistrationAcceptedResponse.generic(),
                        response.getBody()
                )
        );
    }

    @Test
    void handleEmailUniqueConstraintViolationShouldReturnGenericAcceptedResponse() {
        ConstraintViolationException hibernateException =
                new ConstraintViolationException(
                        "Duplicate email",
                        new SQLException("duplicate key", "23505"),
                        "uk_users_email_lower"
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Email already exists",
                        hibernateException
                );

        ResponseEntity<?> response =
                handler.handleDataConflict(exception);

        assertNoStore(response);

        assertAll(
                () -> assertEquals(HttpStatus.ACCEPTED, response.getStatusCode()),
                () -> assertEquals(
                        RegistrationAcceptedResponse.generic(),
                        response.getBody()
                )
        );
    }

    @Test
    void handleDifferentConstraintViolationShouldRemainDataConflict() {
        ConstraintViolationException hibernateException =
                new ConstraintViolationException(
                        "Duplicate workspace slug",
                        new SQLException("duplicate key", "23505"),
                        "uk_workspaces_slug"
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Workspace conflict",
                        hibernateException
                );

        ResponseEntity<?> response =
                handler.handleDataConflict(exception);

        assertNoStore(response);

        assertAll(
                () -> assertEquals(HttpStatus.CONFLICT, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        "DATA_CONFLICT",
                        ((ProblemDetail) response.getBody())
                                .getProperties().get("code")
                )
        );
    }


    @Test
    void handleInvalidEmailVerificationTokenShouldReturnGenericBadRequest() {
        ResponseEntity<ProblemDetail> response =
                handler.handleInvalidEmailVerificationToken(
                        new InvalidEmailVerificationTokenException()
                );

        assertNoStore(response);

        assertAll(
                () -> assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        "Email verification failed",
                        response.getBody().getTitle()
                ),
                () -> assertEquals(
                        "The verification link is invalid or expired.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "INVALID_EMAIL_VERIFICATION_TOKEN",
                        response.getBody().getProperties().get("code")
                )
        );
    }

    @Test
    void handleDataConflictWithoutHibernateConstraintShouldRemainDataConflict() {
        ResponseEntity<?> response =
                handler.handleDataConflict(
                        new DataIntegrityViolationException("Simulated conflict")
                );

        assertNoStore(response);

        assertAll(
                () -> assertEquals(HttpStatus.CONFLICT, response.getStatusCode()),
                () -> assertEquals(
                        "DATA_CONFLICT",
                        ((ProblemDetail) response.getBody())
                                .getProperties().get("code")
                )
        );
    }

    @Test
    void handleInvalidWorkspaceInvitationShouldReturnGenericBadRequest() {
        Reason[] genericReasons = {
                Reason.TOKEN_NOT_FOUND,
                Reason.WRONG_USER,
                Reason.WRONG_WORKSPACE,
                Reason.EXPIRED,
                Reason.REVOKED,
                Reason.ALREADY_ACCEPTED,
                Reason.MEMBERSHIP_NOT_INVITED,
                Reason.WORKSPACE_UNAVAILABLE,
                Reason.USER_UNAVAILABLE
        };

        for (Reason reason : genericReasons) {
            ResponseEntity<ProblemDetail> response =
                    handler.handleInvalidWorkspaceMemberInvitation(
                            new InvalidWorkspaceMemberInvitationException(reason)
                    );

            assertNoStore(response);
            assertAll(
                    () -> assertEquals(
                            HttpStatus.BAD_REQUEST,
                            response.getStatusCode()
                    ),
                    () -> assertNotNull(response.getBody()),
                    () -> assertEquals(
                            "Invitation cannot be accepted",
                            response.getBody().getTitle()
                    ),
                    () -> assertEquals(
                            "The invitation is invalid, expired, or no longer available.",
                            response.getBody().getDetail()
                    ),
                    () -> assertEquals(
                            "INVALID_WORKSPACE_INVITATION",
                            response.getBody().getProperties().get("code")
                    ),
                    () -> assertFalse(
                            response.getBody().getDetail().contains(reason.name())
                    )
            );
        }
    }

    @Test
    void handleInvitationNotAvailableShouldReturnGenericBadRequest() {
        for (WorkspaceMemberInvitationNotAvailableException.Reason reason
                : WorkspaceMemberInvitationNotAvailableException.Reason.values()) {
            ResponseEntity<ProblemDetail> response =
                    handler.handleInvitationNotAvailable(
                            new WorkspaceMemberInvitationNotAvailableException(reason)
                    );

            assertNoStore(response);
            assertAll(
                    () -> assertEquals(
                            HttpStatus.BAD_REQUEST,
                            response.getStatusCode()
                    ),
                    () -> assertNotNull(response.getBody()),
                    () -> assertEquals(
                            "Invitation cannot be created",
                            response.getBody().getTitle()
                    ),
                    () -> assertEquals(
                            "The invitation request cannot be completed.",
                            response.getBody().getDetail()
                    ),
                    () -> assertEquals(
                            "INVITATION_NOT_AVAILABLE",
                            response.getBody().getProperties().get("code")
                    ),
                    () -> assertFalse(
                            response.getBody().getDetail().contains(reason.name())
                    )
            );
        }
    }

    @Test
    void handleInvitationInvariantViolationShouldReturnGenericServerError() {
        for (WorkspaceInvitationInvariantException.InvariantReason reason
                : WorkspaceInvitationInvariantException.InvariantReason.values()) {
            ResponseEntity<ProblemDetail> response =
                    handler.handleInvitationInvariantViolation(
                            new WorkspaceInvitationInvariantException(reason)
                    );

            assertNoStore(response);
            assertAll(
                    () -> assertEquals(
                            HttpStatus.INTERNAL_SERVER_ERROR,
                            response.getStatusCode()
                    ),
                    () -> assertNotNull(response.getBody()),
                    () -> assertEquals(
                            "Internal server error",
                            response.getBody().getTitle()
                    ),
                    () -> assertEquals(
                            "An unexpected error occurred.",
                            response.getBody().getDetail()
                    ),
                    () -> assertEquals(
                            "INTERNAL_SERVER_ERROR",
                            response.getBody().getProperties().get("code")
                    ),
                    () -> assertFalse(
                            response.getBody().getDetail().contains(reason.name())
                    )
            );
        }
    }

    @Test
    void handleInvitationAlreadyPendingShouldReturnConflict() {
        ResponseEntity<ProblemDetail> response =
                handler.handleInvitationAlreadyPending(
                        new WorkspaceMemberInvitationAlreadyPendingException()
                );

        assertNoStore(response);
        assertAll(
                () -> assertEquals(HttpStatus.CONFLICT, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        "Invitation already pending",
                        response.getBody().getTitle()
                ),
                () -> assertEquals(
                        "An invitation for this user is already pending.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "INVITATION_ALREADY_PENDING",
                        response.getBody().getProperties().get("code")
                )
        );
    }

    @Test
    void handleInvitationPendingConstraintViolationShouldReturnAlreadyPendingConflict() {
        ConstraintViolationException hibernateException =
                new ConstraintViolationException(
                        "Pending invitation conflict",
                        new SQLException("duplicate key", "23505"),
                        "uk_workspace_member_invitation_pending"
                );

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException(
                        "Invitation conflict",
                        hibernateException
                );

        ResponseEntity<?> response = handler.handleDataConflict(exception);

        assertNoStore(response);
        assertAll(
                () -> assertEquals(HttpStatus.CONFLICT, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        "INVITATION_ALREADY_PENDING",
                        ((ProblemDetail) response.getBody())
                                .getProperties().get("code")
                )
        );
    }

    @Test
    void handleUnexpectedExceptionShouldReturnGenericServerError() {
        ResponseEntity<ProblemDetail> response =
                handler.handleUnexpectedException(
                        new RuntimeException("unexpected secret detail")
                );

        assertNoStore(response);
        assertAll(
                () -> assertEquals(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        response.getStatusCode()
                ),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        "Internal server error",
                        response.getBody().getTitle()
                ),
                () -> assertEquals(
                        "An unexpected error occurred.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "INTERNAL_SERVER_ERROR",
                        response.getBody().getProperties().get("code")
                ),
                () -> assertFalse(
                        response.getBody().getDetail().contains("secret")
                )
        );
    }

    @Test
    void handleUnexpectedExceptionShouldPreserveFrameworkClientErrorStatus() {
        ResponseEntity<ProblemDetail> response =
                handler.handleUnexpectedException(
                        new HttpRequestMethodNotSupportedException("PATCH")
                );

        assertNoStore(response);
        assertAll(
                () -> assertEquals(
                        HttpStatus.METHOD_NOT_ALLOWED,
                        response.getStatusCode()
                ),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        "Method Not Allowed",
                        response.getBody().getTitle()
                ),
                () -> assertEquals(
                        "The request could not be processed.",
                        response.getBody().getDetail()
                ),
                () -> assertEquals(
                        "METHOD_NOT_ALLOWED",
                        response.getBody().getProperties().get("code")
                )
        );
    }

    @Test
    void handleInvitationNotFoundAndNotPendingShouldReturnMappedProblems() {
        assertProblem(
                handler.handleInvitationNotFound(
                        new WorkspaceMemberInvitationNotFoundException()),
                HttpStatus.NOT_FOUND,
                "INVITATION_NOT_FOUND"
        );
        assertProblem(
                handler.handleInvitationNotPending(
                        new WorkspaceMemberInvitationNotPendingException()),
                HttpStatus.CONFLICT,
                "INVITATION_NOT_PENDING"
        );
    }

    @Test
    void handleMembershipOperationErrorsShouldReturnMappedProblems() {
        assertProblem(
                handler.handleMemberNotFound(new WorkspaceMemberNotFoundException()),
                HttpStatus.NOT_FOUND,
                "MEMBER_NOT_FOUND"
        );
        assertProblem(
                handler.handleInvalidMembershipOperation(
                        new InvalidWorkspaceMembershipOperationException()),
                HttpStatus.CONFLICT,
                "INVALID_MEMBERSHIP_STATE"
        );
        assertProblem(
                handler.handleLastOwnerProtection(
                        new LastWorkspaceOwnerProtectionException()),
                HttpStatus.CONFLICT,
                "LAST_OWNER_PROTECTION"
        );
        assertProblem(
                handler.handleMemberRolesRequired(new MemberRolesRequiredException()),
                HttpStatus.CONFLICT,
                "MEMBER_ROLES_REQUIRED"
        );
        assertProblem(
                handler.handleInvalidWorkspaceRole(new InvalidWorkspaceRoleException()),
                HttpStatus.BAD_REQUEST,
                "VALIDATION_FAILED"
        );
    }

    private void assertProblem(
            ResponseEntity<ProblemDetail> response,
            HttpStatus expectedStatus,
            String expectedCode
    ) {
        assertNoStore(response);
        assertAll(
                () -> assertEquals(expectedStatus, response.getStatusCode()),
                () -> assertNotNull(response.getBody()),
                () -> assertEquals(
                        expectedCode,
                        response.getBody().getProperties().get("code")
                )
        );
    }

    private void assertNoStore(ResponseEntity<?> response) {
        assertAll(
                () -> assertEquals("no-store", response.getHeaders().getCacheControl()),
                () -> assertEquals(
                        "no-cache",
                        response.getHeaders().getFirst("Pragma")
                )
        );
    }

    private void sampleMethod(String value) {
        // Used to provide a real MethodParameter for validation testing.
    }

}
