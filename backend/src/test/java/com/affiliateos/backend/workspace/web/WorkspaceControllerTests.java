package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.platform.exception.ApiExceptionHandler;
import com.affiliateos.backend.platform.security.ApiSecurityErrorHandler;
import com.affiliateos.backend.platform.security.SecurityConfiguration;
import com.affiliateos.backend.workspace.application.WorkspaceCreationService;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = WorkspaceController.class)
@Import({
        SecurityConfiguration.class,
        ApiSecurityErrorHandler.class,
        ApiExceptionHandler.class
})
class WorkspaceControllerTests {

    private static final UUID USER_ID =
            UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private static final UUID WORKSPACE_ID =
            UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkspaceCreationService workspaceCreationService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private Workspace workspace;

    @BeforeEach
    void setUp() {
        workspace = mock(Workspace.class);

        when(workspace.getId()).thenReturn(WORKSPACE_ID);
        when(workspace.getName()).thenReturn("My Workspace");
        when(workspace.getSlug()).thenReturn("my-workspace");
        when(workspace.getStatus()).thenReturn(WorkspaceStatus.ACTIVE);

        when(workspaceCreationService.createWorkspace(
                eq(USER_ID),
                eq("My Workspace")
        )).thenReturn(workspace);
    }

    @Test
    void createWorkspaceShouldReturnCreatedAndMapResponse() throws Exception {
        mockMvc.perform(post("/api/v1/workspaces")
                        .with(jwt().jwt(token ->
                                token.subject(USER_ID.toString())
                        ))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "My Workspace"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(WORKSPACE_ID.toString()))
                .andExpect(jsonPath("$.name").value("My Workspace"))
                .andExpect(jsonPath("$.slug").value("my-workspace"))
                .andExpect(jsonPath("$.status")
                        .value(WorkspaceStatus.ACTIVE.name()));

        verify(workspaceCreationService).createWorkspace(
                USER_ID,
                "My Workspace"
        );
    }

    @Test
    void createWorkspaceShouldIgnoreClientIdentityAndRoleFields()
            throws Exception {
        mockMvc.perform(post("/api/v1/workspaces")
                        .with(jwt().jwt(token ->
                                token.subject(USER_ID.toString())
                        ))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "My Workspace",
                                  "userId": "cccccccc-cccc-cccc-cccc-cccccccccccc",
                                  "roleCode": "ADMIN"
                                }
                                """))
                .andExpect(status().isCreated());

        verify(workspaceCreationService).createWorkspace(
                USER_ID,
                "My Workspace"
        );
    }

    @Test
    void createWorkspaceShouldRejectMissingName() throws Exception {
        mockMvc.perform(post("/api/v1/workspaces")
                        .with(jwt().jwt(token ->
                                token.subject(USER_ID.toString())
                        ))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createWorkspaceShouldRejectBlankAndOversizedNames()
            throws Exception {
        String[] invalidRequests = {
                """
                {"name": ""}
                """,
                """
                {"name": "   "}
                """,
                "{\"name\":\"" + "a".repeat(121) + "\"}"
        };

        for (String requestBody : invalidRequests) {
            mockMvc.perform(post("/api/v1/workspaces")
                            .with(jwt().jwt(token ->
                                    token.subject(USER_ID.toString())
                            ))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void createWorkspaceShouldRejectUnauthenticatedRequest()
            throws Exception {
        mockMvc.perform(post("/api/v1/workspaces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "My Workspace"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createWorkspaceShouldRejectInvalidJwtSubject()
            throws Exception {
        mockMvc.perform(post("/api/v1/workspaces")
                        .with(jwt().jwt(token ->
                                token.subject("not-a-uuid")
                        ))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "My Workspace"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code")
                        .value("WORKSPACE_ACCESS_DENIED"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"));
    }

    @Test
    void createWorkspaceShouldReturnForbiddenWhenServiceDeniesAccess()
            throws Exception {
        when(workspaceCreationService.createWorkspace(
                eq(USER_ID),
                eq("My Workspace")
        )).thenThrow(new WorkspaceAccessDeniedException());

        mockMvc.perform(post("/api/v1/workspaces")
                        .with(jwt().jwt(token ->
                                token.subject(USER_ID.toString())
                        ))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "My Workspace"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title")
                        .value("Workspace access denied"))
                .andExpect(jsonPath("$.code")
                        .value("WORKSPACE_ACCESS_DENIED"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"));
    }
}
