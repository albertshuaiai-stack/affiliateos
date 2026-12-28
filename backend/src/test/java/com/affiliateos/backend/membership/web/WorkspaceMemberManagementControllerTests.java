package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMembershipOperationException;
import com.affiliateos.backend.membership.application.InvalidWorkspaceRoleException;
import com.affiliateos.backend.membership.application.LastWorkspaceOwnerProtectionException;
import com.affiliateos.backend.membership.application.MemberRolesRequiredException;
import com.affiliateos.backend.membership.application.WorkspaceMemberManagementService;
import com.affiliateos.backend.membership.application.WorkspaceMemberNotFoundException;
import com.affiliateos.backend.membership.application.WorkspaceMembershipQueryService;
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

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = WorkspaceMembershipController.class)
@Import({
        SecurityConfiguration.class,
        ApiSecurityErrorHandler.class,
        ApiExceptionHandler.class
})
class WorkspaceMemberManagementControllerTests {

    private static final UUID USER_ID =
            UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID WORKSPACE_ID =
            UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID TARGET_ID =
            UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final UUID MEMBERSHIP_ID =
            UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final String TARGET_EMAIL = "target@example.test";

    private static final String BASE_PATH =
            "/api/v1/workspaces/{workspaceId}/members/{userId}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkspaceMembershipQueryService queryService;

    @MockitoBean
    private WorkspaceMemberManagementService managementService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        when(managementService.suspendMember(WORKSPACE_ID, USER_ID, TARGET_ID))
                .thenReturn(membershipResponse("SUSPENDED"));
        when(managementService.reactivateMember(WORKSPACE_ID, USER_ID, TARGET_ID))
                .thenReturn(membershipResponse("ACTIVE"));
        when(managementService.removeMember(WORKSPACE_ID, USER_ID, TARGET_ID))
                .thenReturn(membershipResponse("REMOVED"));
        when(managementService.updateRoles(
                WORKSPACE_ID,
                USER_ID,
                TARGET_ID,
                List.of("ADMIN", "MEMBER")
        )).thenReturn(new WorkspaceMembershipResponse(
                MEMBERSHIP_ID,
                TARGET_ID,
                TARGET_EMAIL,
                "Target User",
                "ACTIVE",
                Instant.parse("2026-12-29T00:00:00Z"),
                Instant.parse("2026-12-29T00:00:00Z"),
                List.of(
                        new MembershipRoleResponse("ADMIN", "Admin"),
                        new MembershipRoleResponse("MEMBER", "Member")
                )
        ));
    }

    @Test
    void suspendShouldReturnOkWithNoStore() throws Exception {
        mockMvc.perform(post(BASE_PATH + "/suspend", WORKSPACE_ID, TARGET_ID)
                        .with(userJwt()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.userId").value(TARGET_ID.toString()));

        verify(managementService).suspendMember(
                WORKSPACE_ID, USER_ID, TARGET_ID);
        verifyNoInteractions(queryService);
    }

    @Test
    void reactivateShouldReturnOkWithNoStore() throws Exception {
        mockMvc.perform(post(BASE_PATH + "/reactivate", WORKSPACE_ID, TARGET_ID)
                        .with(userJwt()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        verify(managementService).reactivateMember(
                WORKSPACE_ID, USER_ID, TARGET_ID);
    }

    @Test
    void removeShouldReturnOkWithRemovedStatus() throws Exception {
        mockMvc.perform(post(BASE_PATH + "/remove", WORKSPACE_ID, TARGET_ID)
                        .with(userJwt()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("REMOVED"));

        verify(managementService).removeMember(
                WORKSPACE_ID, USER_ID, TARGET_ID);
    }

    @Test
    void selfLeaveShouldCallRemoveWithActorAsTarget() throws Exception {
        doReturn(membershipResponse("REMOVED"))
                .when(managementService)
                .removeMember(WORKSPACE_ID, USER_ID, USER_ID);

        mockMvc.perform(post(BASE_PATH + "/remove", WORKSPACE_ID, USER_ID)
                        .with(userJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMOVED"));

        verify(managementService).removeMember(
                WORKSPACE_ID, USER_ID, USER_ID);
    }

    @Test
    void updateRolesShouldReturnOkWithUpdatedRoles() throws Exception {
        mockMvc.perform(put(BASE_PATH + "/roles", WORKSPACE_ID, TARGET_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"ADMIN\",\"MEMBER\"]}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.roles.length()").value(2))
                .andExpect(jsonPath("$.roles[0].code").value("ADMIN"))
                .andExpect(jsonPath("$.roles[1].code").value("MEMBER"));

        verify(managementService).updateRoles(
                WORKSPACE_ID,
                USER_ID,
                TARGET_ID,
                List.of("ADMIN", "MEMBER")
        );
    }

    @Test
    void updateRolesShouldRejectInvalidRoleRequests() throws Exception {
        String[] invalidBodies = {
                "{}",
                "{\"roleCodes\":null}",
                "{\"roleCodes\":[]}",
                "{\"roleCodes\":[\"\"]}",
                "{\"roleCodes\":[\"   \"]}",
                "{\"roleCodes\":[null]}"
        };

        for (String requestBody : invalidBodies) {
            mockMvc.perform(put(BASE_PATH + "/roles", WORKSPACE_ID, TARGET_ID)
                            .with(userJwt())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }

        verifyNoInteractions(managementService);
    }

    @Test
    void updateRolesShouldForwardDuplicateRoleCodesToService() throws Exception {
        when(managementService.updateRoles(
                WORKSPACE_ID,
                USER_ID,
                TARGET_ID,
                List.of("MEMBER", "MEMBER")
        )).thenReturn(membershipResponse("ACTIVE"));

        mockMvc.perform(put(BASE_PATH + "/roles", WORKSPACE_ID, TARGET_ID)
                        .with(userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"MEMBER\",\"MEMBER\"]}"))
                .andExpect(status().isOk());

        verify(managementService).updateRoles(
                WORKSPACE_ID,
                USER_ID,
                TARGET_ID,
                List.of("MEMBER", "MEMBER")
        );
    }

    @Test
    void managementEndpointsShouldRejectUnauthenticatedRequests()
            throws Exception {
        mockMvc.perform(post(BASE_PATH + "/suspend", WORKSPACE_ID, TARGET_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(put(BASE_PATH + "/roles", WORKSPACE_ID, TARGET_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"MEMBER\"]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(managementService);
    }

    @Test
    void managementEndpointsShouldRejectInvalidJwtSubject() throws Exception {
        mockMvc.perform(post(BASE_PATH + "/suspend", WORKSPACE_ID, TARGET_ID)
                        .with(jwt().jwt(token -> token.subject("not-a-uuid"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        verifyNoInteractions(managementService);
    }

    @Test
    void suspendShouldReturnForbiddenWhenServiceDeniesAccess()
            throws Exception {
        doThrow(new WorkspaceAccessDeniedException())
                .when(managementService)
                .suspendMember(WORKSPACE_ID, USER_ID, TARGET_ID);

        mockMvc.perform(post(BASE_PATH + "/suspend", WORKSPACE_ID, TARGET_ID)
                        .with(userJwt()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void managementErrorsShouldMapToProblemDetails() throws Exception {
        Object[][] cases = {
                {new WorkspaceMemberNotFoundException(), 404, "MEMBER_NOT_FOUND"},
                {new InvalidWorkspaceMembershipOperationException(), 409, "INVALID_MEMBERSHIP_STATE"},
                {new LastWorkspaceOwnerProtectionException(), 409, "LAST_OWNER_PROTECTION"},
                {new MemberRolesRequiredException(), 409, "MEMBER_ROLES_REQUIRED"},
                {new InvalidWorkspaceRoleException(), 400, "VALIDATION_FAILED"}
        };

        for (Object[] testCase : cases) {
            RuntimeException exception = (RuntimeException) testCase[0];
            int expectedStatus = (int) testCase[1];
            String expectedCode = (String) testCase[2];

            doThrow(exception)
                    .when(managementService)
                    .suspendMember(WORKSPACE_ID, USER_ID, TARGET_ID);

            mockMvc.perform(post(BASE_PATH + "/suspend", WORKSPACE_ID, TARGET_ID)
                            .with(userJwt()))
                    .andExpect(status().is(expectedStatus))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.code").value(expectedCode));
        }
    }

    private WorkspaceMembershipResponse membershipResponse(String status) {
        Instant joinedAt = Instant.parse("2026-12-29T00:00:00Z");
        return new WorkspaceMembershipResponse(
                MEMBERSHIP_ID,
                TARGET_ID,
                TARGET_EMAIL,
                "Target User",
                status,
                joinedAt,
                joinedAt,
                List.of(new MembershipRoleResponse("MEMBER", "Member"))
        );
    }

    private RequestPostProcessor userJwt() {
        return jwt().jwt(token -> token.subject(USER_ID.toString()));
    }
}
