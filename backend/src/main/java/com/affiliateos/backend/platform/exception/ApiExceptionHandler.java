package com.affiliateos.backend.platform.exception;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException;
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
import com.affiliateos.backend.membership.web.InvalidMemberPaginationException;

import com.affiliateos.backend.identity.application.EmailAlreadyRegisteredException;
import com.affiliateos.backend.identity.application.EmailVerificationResendRateLimitUnavailableException;
import com.affiliateos.backend.identity.application.InvalidEmailVerificationTokenException;
import com.affiliateos.backend.identity.application.InvalidCredentialsException;
import com.affiliateos.backend.identity.application.InvalidRefreshTokenException;
import com.affiliateos.backend.identity.application.PasswordTooLongException;
import com.affiliateos.backend.identity.web.RegistrationAcceptedResponse;

import org.hibernate.exception.ConstraintViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log =
            LoggerFactory.getLogger(ApiExceptionHandler.class);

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

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(
            MethodArgumentTypeMismatchException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "A request parameter is invalid."
        );

        problem.setTitle("Validation failed");
        problem.setProperty("code", "VALIDATION_FAILED");

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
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

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    public ResponseEntity<?> handleDuplicateEmail(
            EmailAlreadyRegisteredException exception
    ) {
        return registrationAcceptedResponse();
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

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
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

        return errorResponse(HttpStatus.UNAUTHORIZED, problem);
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

        return errorResponse(HttpStatus.UNAUTHORIZED, problem);
    }


    @ExceptionHandler(EmailVerificationResendRateLimitUnavailableException.class)
    public ResponseEntity<ProblemDetail> handleEmailVerificationRateLimitUnavailable(
            EmailVerificationResendRateLimitUnavailableException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "The service is temporarily unavailable. Please try again later."
        );

        problem.setTitle("Service temporarily unavailable");
        problem.setProperty("code", "RATE_LIMIT_SERVICE_UNAVAILABLE");

        return errorResponse(HttpStatus.SERVICE_UNAVAILABLE, problem);
    }

    @ExceptionHandler(InvalidEmailVerificationTokenException.class)
    public ResponseEntity<ProblemDetail> handleInvalidEmailVerificationToken(
            InvalidEmailVerificationTokenException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The verification link is invalid or expired."
        );

        problem.setTitle("Email verification failed");
        problem.setProperty("code", "INVALID_EMAIL_VERIFICATION_TOKEN");

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> handleDataConflict(
            DataIntegrityViolationException exception
    ) {
        if (hasConstraintName(exception, "uk_users_email_lower")) {
            return registrationAcceptedResponse();
        }

        if (hasConstraintName(
                exception,
                "uk_workspace_member_invitation_pending"
        )) {
            return invitationAlreadyPendingResponse();
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "The request conflicts with existing data."
        );

        problem.setTitle("Data conflict");
        problem.setProperty("code", "DATA_CONFLICT");

        return errorResponse(HttpStatus.CONFLICT, problem);
    }

    @ExceptionHandler(InvalidMemberPaginationException.class)
    public ResponseEntity<ProblemDetail> handleInvalidMemberPagination(
            InvalidMemberPaginationException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Page must be non-negative and size must be between 1 and 100."
        );

        problem.setTitle("Invalid pagination parameters");
        problem.setProperty("code", "INVALID_MEMBER_PAGINATION");

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(WorkspaceAccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleWorkspaceAccessDenied(
            WorkspaceAccessDeniedException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.FORBIDDEN,
                "You do not have access to perform this workspace operation."
        );

        problem.setTitle("Workspace access denied");
        problem.setProperty("code", "WORKSPACE_ACCESS_DENIED");

        return errorResponse(HttpStatus.FORBIDDEN, problem);
    }

    @ExceptionHandler(WorkspaceMemberInvitationAlreadyPendingException.class)
    public ResponseEntity<ProblemDetail> handleInvitationAlreadyPending(
            WorkspaceMemberInvitationAlreadyPendingException exception
    ) {
        return invitationAlreadyPendingResponse();
    }

    @ExceptionHandler(InvalidWorkspaceMemberInvitationException.class)
    public ResponseEntity<ProblemDetail> handleInvalidWorkspaceMemberInvitation(
            InvalidWorkspaceMemberInvitationException exception
    ) {
        log.warn(
                "Workspace member invitation rejected: reason={}",
                exception.getReason()
        );

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The invitation is invalid, expired, or no longer available."
        );

        problem.setTitle("Invitation cannot be accepted");
        problem.setProperty("code", "INVALID_WORKSPACE_INVITATION");

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(WorkspaceMemberInvitationNotAvailableException.class)
    public ResponseEntity<ProblemDetail> handleInvitationNotAvailable(
            WorkspaceMemberInvitationNotAvailableException exception
    ) {
        log.warn(
                "Workspace member invitation not available: reason={}",
                exception.getReason()
        );

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "The invitation request cannot be completed."
        );

        problem.setTitle("Invitation cannot be created");
        problem.setProperty("code", "INVITATION_NOT_AVAILABLE");

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(WorkspaceMemberInvitationNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleInvitationNotFound(
            WorkspaceMemberInvitationNotFoundException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                "The invitation was not found."
        );

        problem.setTitle("Invitation not found");
        problem.setProperty("code", "INVITATION_NOT_FOUND");

        return errorResponse(HttpStatus.NOT_FOUND, problem);
    }

    @ExceptionHandler(WorkspaceMemberInvitationNotPendingException.class)
    public ResponseEntity<ProblemDetail> handleInvitationNotPending(
            WorkspaceMemberInvitationNotPendingException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "The invitation is no longer pending."
        );

        problem.setTitle("Invitation not pending");
        problem.setProperty("code", "INVITATION_NOT_PENDING");

        return errorResponse(HttpStatus.CONFLICT, problem);
    }

    @ExceptionHandler(WorkspaceMemberNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleMemberNotFound(
            WorkspaceMemberNotFoundException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                "The workspace member was not found."
        );

        problem.setTitle("Member not found");
        problem.setProperty("code", "MEMBER_NOT_FOUND");

        return errorResponse(HttpStatus.NOT_FOUND, problem);
    }

    @ExceptionHandler(InvalidWorkspaceMembershipOperationException.class)
    public ResponseEntity<ProblemDetail> handleInvalidMembershipOperation(
            InvalidWorkspaceMembershipOperationException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "The workspace membership cannot be changed in its current state."
        );

        problem.setTitle("Invalid membership state");
        problem.setProperty("code", "INVALID_MEMBERSHIP_STATE");

        return errorResponse(HttpStatus.CONFLICT, problem);
    }

    @ExceptionHandler(LastWorkspaceOwnerProtectionException.class)
    public ResponseEntity<ProblemDetail> handleLastOwnerProtection(
            LastWorkspaceOwnerProtectionException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "The workspace must keep at least one active owner."
        );

        problem.setTitle("Last owner protection");
        problem.setProperty("code", "LAST_OWNER_PROTECTION");

        return errorResponse(HttpStatus.CONFLICT, problem);
    }

    @ExceptionHandler(MemberRolesRequiredException.class)
    public ResponseEntity<ProblemDetail> handleMemberRolesRequired(
            MemberRolesRequiredException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "A workspace member must have at least one role."
        );

        problem.setTitle("Member roles required");
        problem.setProperty("code", "MEMBER_ROLES_REQUIRED");

        return errorResponse(HttpStatus.CONFLICT, problem);
    }

    @ExceptionHandler(InvalidWorkspaceRoleException.class)
    public ResponseEntity<ProblemDetail> handleInvalidWorkspaceRole(
            InvalidWorkspaceRoleException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "One or more request fields are invalid."
        );

        problem.setTitle("Validation failed");
        problem.setProperty("code", "VALIDATION_FAILED");

        return errorResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(WorkspaceInvitationInvariantException.class)
    public ResponseEntity<ProblemDetail> handleInvitationInvariantViolation(
            WorkspaceInvitationInvariantException exception
    ) {
        log.error(
                "Workspace invitation invariant violated: reason={}",
                exception.getReason()
        );

        return internalServerErrorResponse();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpectedException(
            Exception exception
    ) {
        if (exception instanceof ErrorCodeCarrier carrier) {
            return handleErrorCodeCarrier(exception, carrier);
        }

        if (exception instanceof ErrorResponse errorResponse) {
            return frameworkErrorResponse(errorResponse);
        }

        log.error("Unexpected server error", exception);

        return internalServerErrorResponse();
    }

    private ResponseEntity<ProblemDetail> handleErrorCodeCarrier(
            Exception exception,
            ErrorCodeCarrier carrier
    ) {
        HttpStatusCode status = carrier.status();
        if (status == null) {
            return internalServerErrorResponse();
        }

        String detail = exception.getMessage();
        if (detail == null || detail.isBlank()) {
            detail = "The request could not be processed.";
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);

        String title = carrier.title();
        if (title == null || title.isBlank()) {
            title = status instanceof HttpStatus httpStatus
                    ? httpStatus.getReasonPhrase()
                    : "Request error";
        }
        problem.setTitle(title);
        problem.setProperty("code", carrier.code());

        carrier.properties().forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null) {
                return;
            }
            if (codeCarrierReservedProperties().contains(key)) {
                return;
            }
            if (!(value instanceof String || value instanceof Number || value instanceof Boolean)) {
                return;
            }
            problem.setProperty(key, value);
        });

        if (status.is5xxServerError()) {
            log.error("Request failed: code={} exception={}", carrier.code(), exception.getClass().getSimpleName());
        } else {
            log.warn("Request rejected: code={}", carrier.code());
        }

        return ResponseEntity.status(status)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(problem);
    }

    private static java.util.Set<String> codeCarrierReservedProperties() {
        return java.util.Set.of(
                "code",
                "type",
                "title",
                "status",
                "detail",
                "instance"
        );
    }

    private ResponseEntity<ProblemDetail> frameworkErrorResponse(
            ErrorResponse errorResponse
    ) {
        HttpStatusCode status = errorResponse.getStatusCode();

        String code;
        String title;

        if (status instanceof HttpStatus httpStatus) {
            code = httpStatus.name();
            title = httpStatus.getReasonPhrase();
        } else {
            code = "REQUEST_FAILED";
            title = "Request error";
        }

        log.debug("Request rejected by framework: code={}", code);

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                status,
                "The request could not be processed."
        );

        problem.setTitle(title);
        problem.setProperty("code", code);

        return ResponseEntity.status(status)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(problem);
    }

    private ResponseEntity<ProblemDetail> invitationAlreadyPendingResponse() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "An invitation for this user is already pending."
        );

        problem.setTitle("Invitation already pending");
        problem.setProperty("code", "INVITATION_ALREADY_PENDING");

        return errorResponse(HttpStatus.CONFLICT, problem);
    }

    private ResponseEntity<ProblemDetail> internalServerErrorResponse() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred."
        );

        problem.setTitle("Internal server error");
        problem.setProperty("code", "INTERNAL_SERVER_ERROR");

        return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, problem);
    }

    private boolean hasConstraintName(
            Throwable exception,
            String expectedConstraintName
    ) {
        Throwable current = exception;

        while (current != null) {
            if (current instanceof ConstraintViolationException violation
                    && expectedConstraintName.equals(
                            violation.getConstraintName()
                    )) {
                return true;
            }

            Throwable next = current.getCause();
            if (next == current) {
                break;
            }
            current = next;
        }

        return false;
    }

    private ResponseEntity<RegistrationAcceptedResponse>
    registrationAcceptedResponse() {
        return ResponseEntity.accepted()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(RegistrationAcceptedResponse.generic());
    }



    private ResponseEntity<ProblemDetail> errorResponse(
            HttpStatus status,
            ProblemDetail problem
    ) {
        return ResponseEntity.status(status)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(problem);
    }

}
