package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException.Reason;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException.InvariantReason;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationAcceptanceService;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationAlreadyPendingException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationNotAvailableException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationNotFoundException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationNotPendingException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationRevocationService;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationService;
import com.affiliateos.backend.platform.exception.ApiExceptionHandler;
import com.affiliateos.backend.platform.security.ApiSecurityErrorHandler;
import com.affiliateos.backend.platform.security.SecurityConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = WorkspaceMemberInvitationController.class)
@Import({
        SecurityConfiguration.class,
        ApiSecurityErrorHandler.class,
        ApiExceptionHandler.class
})
class WorkspaceMemberInvitationControllerTests {

    private static final UUID USER_ID =
            UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID WORKSPACE_ID =
            UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID MEMBERSHIP_ID =
            UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID INVITATION_ID =
            UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");
    private static final String INVITED_EMAIL = "invitee@example.test";
    private static final String RAW_TOKEN = "raw-invitation-token";

    private static final String CREATE_PATH =
            "/api/v1/workspaces/{workspaceId}/members/invitations";
    private static final String ACCEPT_PATH =
            "/api/v1/workspaces/{workspaceId}/members/invitations/accept";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkspaceMemberInvitationService invitationService;

    @MockitoBean
    private WorkspaceMemberInvitationAcceptanceService acceptanceService;

    @MockitoBean
    private WorkspaceMemberInvitationRevocationService revocationService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        when(invitationService.createInvitation(
                WORKSPACE_ID,
                INVITED_EMAIL,
                USER_ID
        )).thenReturn(new WorkspaceMemberInvitationCreatedResponse(
                INVITATION_ID,
                RAW_TOKEN,
                Instant.parse("2027-01-05T00:00:00Z"),
                "PENDING"
        ));

        Instant joinedAt = Instant.parse("2026-12-29T00:00:00Z");

        when(acceptanceService.acceptInvitation(
                WORKSPACE_ID,
                USER_ID,
                RAW_TOKEN
        )).thenReturn(new WorkspaceMembershipResponse(
                MEMBERSHIP_ID,
                USER_ID,
                INVITED_EMAIL,
                "Invitee",
                "ACTIVE",
                joinedAt,
                joinedAt.minusSeconds(3600),
                List.of(new MembershipRoleResponse("MEMBER", "Member"))
        ));
    }

    @Test
    void createInvitationShouldReturnCreatedWithNoStoreAndToken() throws Exception {
        mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "invitee@example.test"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.invitationId").value(INVITATION_ID.toString()))
                .andExpect(jsonPath("$.token").value(RAW_TOKEN))
                .andExpect(jsonPath("$.expiresAt").exists())
                .andExpect(jsonPath("$.status").value("PENDING"));

        verify(invitationService).createInvitation(
                WORKSPACE_ID,
                INVITED_EMAIL,
                USER_ID
        );
        verifyNoInteractions(acceptanceService);
    }

    @Test
    void createInvitationShouldIgnoreClientSuppliedIdentityAndRoleFields()
            throws Exception {
        mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "invitee@example.test",
                                  "userId": "dddddddd-dddd-dddd-dddd-dddddddddddd",
                                  "roleCode": "OWNER"
                                }
                                """))
                .andExpect(status().isCreated());

        verify(invitationService).createInvitation(
                WORKSPACE_ID,
                INVITED_EMAIL,
                USER_ID
        );
        verifyNoInteractions(acceptanceService);
    }

    @Test
    void createInvitationShouldRejectInvalidEmailRequests() throws Exception {
        String[] invalidBodies = {
                "{}",
                "{\"email\":\"\"}",
                "{\"email\":\"   \"}",
                "{\"email\":\"not-an-email\"}",
                "{\"email\":\"" + "a".repeat(320) + "@example.test\"}"
        };

        for (String requestBody : invalidBodies) {
            mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                            .with(userJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.title").value("Validation failed"));
        }

        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void createInvitationShouldRejectUnauthenticatedRequest() throws Exception {
        mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.test\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void createInvitationShouldRejectInvalidJwtSubject() throws Exception {
        mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .with(jwt().jwt(token -> token.subject("not-a-uuid")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.test\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void createInvitationShouldReturnForbiddenWhenServiceDeniesAccess()
            throws Exception {
        doThrow(new WorkspaceAccessDeniedException())
                .when(invitationService)
                .createInvitation(WORKSPACE_ID, INVITED_EMAIL, USER_ID);

        mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.test\"}"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void createInvitationShouldReturnConflictWhenInvitationAlreadyPending()
            throws Exception {
        doThrow(new WorkspaceMemberInvitationAlreadyPendingException())
                .when(invitationService)
                .createInvitation(WORKSPACE_ID, INVITED_EMAIL, USER_ID);

        mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.test\"}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.title").value("Invitation already pending"))
                .andExpect(jsonPath("$.detail")
                        .value("An invitation for this user is already pending."))
                .andExpect(jsonPath("$.code").value("INVITATION_ALREADY_PENDING"));
    }

    @Test
    void createInvitationShouldReturnGenericBadRequestForUnavailableInvitation()
            throws Exception {
        for (WorkspaceMemberInvitationNotAvailableException.Reason reason
                : WorkspaceMemberInvitationNotAvailableException.Reason.values()) {
            doThrow(new WorkspaceMemberInvitationNotAvailableException(reason))
                    .when(invitationService)
                    .createInvitation(WORKSPACE_ID, INVITED_EMAIL, USER_ID);

            String body = mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                            .with(userJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"invitee@example.test\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(header().string("Pragma", "no-cache"))
                    .andExpect(jsonPath("$.title")
                            .value("Invitation cannot be created"))
                    .andExpect(jsonPath("$.detail")
                            .value("The invitation request cannot be completed."))
                    .andExpect(jsonPath("$.code")
                            .value("INVITATION_NOT_AVAILABLE"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString();

            assertFalse(body.contains(reason.name()));
            assertFalse(body.contains("invitee@example.test"));
        }
    }

    @Test
    void createInvitationShouldReturnGenericServerErrorForInvariantViolations()
            throws Exception {
        for (InvariantReason reason : InvariantReason.values()) {
            doThrow(new WorkspaceInvitationInvariantException(reason))
                    .when(invitationService)
                    .createInvitation(WORKSPACE_ID, INVITED_EMAIL, USER_ID);

            String body = mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                            .with(userJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"invitee@example.test\"}"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.title").value("Internal server error"))
                    .andExpect(jsonPath("$.detail")
                            .value("An unexpected error occurred."))
                    .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString();

            assertFalse(body.contains(reason.name()));
        }
    }

    @Test
    void acceptInvitationShouldReturnOkWithMembershipAndNoStore()
            throws Exception {
        mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"raw-invitation-token\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.membershipId").value(MEMBERSHIP_ID.toString()))
                .andExpect(jsonPath("$.userId").value(USER_ID.toString()))
                .andExpect(jsonPath("$.email").value(INVITED_EMAIL))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0].code").value("MEMBER"));

        verify(acceptanceService).acceptInvitation(
                WORKSPACE_ID,
                USER_ID,
                RAW_TOKEN
        );
        verifyNoInteractions(invitationService);
    }

    @Test
    void acceptInvitationShouldIgnoreClientSuppliedIdentityAndRoleFields()
            throws Exception {
        mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "token": "raw-invitation-token",
                                  "userId": "dddddddd-dddd-dddd-dddd-dddddddddddd",
                                  "role": "OWNER",
                                  "roleCode": "OWNER"
                                }
                                """))
                .andExpect(status().isOk());

        verify(acceptanceService).acceptInvitation(
                WORKSPACE_ID,
                USER_ID,
                RAW_TOKEN
        );
        verifyNoInteractions(invitationService);
    }

    @Test
    void acceptInvitationShouldRejectInvalidTokenRequests() throws Exception {
        String[] invalidBodies = {
                "{}",
                "{\"token\":\"\"}",
                "{\"token\":\"   \"}",
                "{\"token\":\"" + "a".repeat(129) + "\"}"
        };

        for (String requestBody : invalidBodies) {
            mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                            .with(userJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.title").value("Validation failed"));
        }

        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void acceptInvitationShouldRejectUnauthenticatedRequest() throws Exception {
        mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"raw-invitation-token\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void acceptInvitationShouldRejectInvalidJwtSubject() throws Exception {
        mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                        .with(jwt().jwt(token -> token.subject("not-a-uuid")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"raw-invitation-token\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void acceptInvitationShouldReturnGenericBadRequestForEveryInvalidReason()
            throws Exception {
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
            doThrow(new InvalidWorkspaceMemberInvitationException(reason))
                    .when(acceptanceService)
                    .acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN);

            String body = mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                            .with(userJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"raw-invitation-token\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.title")
                            .value("Invitation cannot be accepted"))
                    .andExpect(jsonPath("$.detail").value(
                            "The invitation is invalid, expired, or no longer available."
                    ))
                    .andExpect(jsonPath("$.code")
                            .value("INVALID_WORKSPACE_INVITATION"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString();

            assertFalse(
                    body.contains(reason.name()),
                    "Reason must not be exposed in the response"
            );
        }
    }

    @Test
    void acceptInvitationShouldReturnGenericServerErrorForInvariantViolations()
            throws Exception {
        for (InvariantReason reason : InvariantReason.values()) {
            doThrow(new WorkspaceInvitationInvariantException(reason))
                    .when(acceptanceService)
                    .acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN);

            String body = mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                            .with(userJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"raw-invitation-token\"}"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.title").value("Internal server error"))
                    .andExpect(jsonPath("$.detail")
                            .value("An unexpected error occurred."))
                    .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString();

            assertFalse(body.contains(reason.name()));
        }
    }

    @Test
    void createInvitationShouldRejectMalformedJsonWithNoStore() throws Exception {
        mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void createInvitationShouldReturnGenericServerErrorForUnexpectedException()
            throws Exception {
        doThrow(new RuntimeException("unexpected-internal-boom"))
                .when(invitationService)
                .createInvitation(WORKSPACE_ID, INVITED_EMAIL, USER_ID);

        String body = mockMvc.perform(post(CREATE_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.test\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.title").value("Internal server error"))
                .andExpect(jsonPath("$.detail")
                        .value("An unexpected error occurred."))
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertFalse(body.contains("unexpected-internal-boom"));
    }

    @Test
    void acceptInvitationShouldReturnGenericServerErrorForUnexpectedException()
            throws Exception {
        doThrow(new RuntimeException("unexpected-internal-boom"))
                .when(acceptanceService)
                .acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN);

        String body = mockMvc.perform(post(ACCEPT_PATH, WORKSPACE_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"raw-invitation-token\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.title").value("Internal server error"))
                .andExpect(jsonPath("$.detail")
                        .value("An unexpected error occurred."))
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertFalse(body.contains("unexpected-internal-boom"));
    }

    @Test
    void invitationsShouldPreserveFrameworkMethodNotAllowedWithNoStore()
            throws Exception {
        mockMvc.perform(get(CREATE_PATH, WORKSPACE_ID).with(userJwt()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.title").value("Method Not Allowed"))
                .andExpect(jsonPath("$.detail")
                        .value("The request could not be processed."));
    }

    @Test
    void revokeInvitationShouldReturnNoContentWithNoStore() throws Exception {
        mockMvc.perform(post(
                        "/api/v1/workspaces/{workspaceId}/members/invitations/{invitationId}/revoke",
                        WORKSPACE_ID,
                        INVITATION_ID
                )
                        .with(userJwt()))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"));

        verify(revocationService).revokeInvitation(
                WORKSPACE_ID, USER_ID, INVITATION_ID);
        verifyNoInteractions(invitationService, acceptanceService);
    }

    @Test
    void revokeInvitationShouldRejectUnauthenticatedRequest() throws Exception {
        mockMvc.perform(post(
                        "/api/v1/workspaces/{workspaceId}/members/invitations/{invitationId}/revoke",
                        WORKSPACE_ID,
                        INVITATION_ID
                ))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(
                revocationService,
                invitationService,
                acceptanceService
        );
    }

    @Test
    void revokeInvitationShouldRejectInvalidJwtSubject() throws Exception {
        mockMvc.perform(post(
                        "/api/v1/workspaces/{workspaceId}/members/invitations/{invitationId}/revoke",
                        WORKSPACE_ID,
                        INVITATION_ID
                )
                        .with(jwt().jwt(token -> token.subject("not-a-uuid"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        verifyNoInteractions(revocationService);
    }

    @Test
    void revokeInvitationShouldReturnForbiddenWhenServiceDeniesAccess()
            throws Exception {
        doThrow(new WorkspaceAccessDeniedException())
                .when(revocationService)
                .revokeInvitation(WORKSPACE_ID, USER_ID, INVITATION_ID);

        mockMvc.perform(post(
                        "/api/v1/workspaces/{workspaceId}/members/invitations/{invitationId}/revoke",
                        WORKSPACE_ID,
                        INVITATION_ID
                )
                        .with(userJwt()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void revokeInvitationShouldReturnNotFound() throws Exception {
        doThrow(new WorkspaceMemberInvitationNotFoundException())
                .when(revocationService)
                .revokeInvitation(WORKSPACE_ID, USER_ID, INVITATION_ID);

        mockMvc.perform(post(
                        "/api/v1/workspaces/{workspaceId}/members/invitations/{invitationId}/revoke",
                        WORKSPACE_ID,
                        INVITATION_ID
                )
                        .with(userJwt()))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_FOUND"))
                .andExpect(jsonPath("$.title").value("Invitation not found"))
                .andExpect(jsonPath("$.detail")
                        .value("The invitation was not found."));
    }

    @Test
    void revokeInvitationShouldReturnConflictWhenInvitationIsNotPending()
            throws Exception {
        doThrow(new WorkspaceMemberInvitationNotPendingException())
                .when(revocationService)
                .revokeInvitation(WORKSPACE_ID, USER_ID, INVITATION_ID);

        mockMvc.perform(post(
                        "/api/v1/workspaces/{workspaceId}/members/invitations/{invitationId}/revoke",
                        WORKSPACE_ID,
                        INVITATION_ID
                )
                        .with(userJwt()))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_PENDING"))
                .andExpect(jsonPath("$.title").value("Invitation not pending"))
                .andExpect(jsonPath("$.detail")
                        .value("The invitation is no longer pending."));
    }

    private RequestPostProcessor userJwt() {
        return jwt().jwt(token -> token.subject(USER_ID.toString()));
    }
}
