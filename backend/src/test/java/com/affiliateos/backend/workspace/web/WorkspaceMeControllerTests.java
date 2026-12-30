package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAccessSnapshot;
import com.affiliateos.backend.platform.exception.ApiExceptionHandler;
import com.affiliateos.backend.platform.security.ApiSecurityErrorHandler;
import com.affiliateos.backend.platform.security.SecurityConfiguration;
import com.affiliateos.backend.workspace.application.WorkspaceAccessQueryService;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = WorkspaceMeController.class)
@Import({
        SecurityConfiguration.class,
        ApiSecurityErrorHandler.class,
        ApiExceptionHandler.class
})
class WorkspaceMeControllerTests {

    private static final UUID USER_ID =
            UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private static final UUID WORKSPACE_ID =
            UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    private static final UUID OTHER_USER_ID =
            UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");

    private static final String PATH =
            "/api/v1/workspaces/{workspaceId}/me";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkspaceAccessQueryService accessQueryService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void shouldReturnEffectivePermissionContextWithoutStore() throws Exception {
        when(accessQueryService.getMyAccess(USER_ID, WORKSPACE_ID))
                .thenReturn(new WorkspaceAccessSnapshot(
                        WORKSPACE_ID,
                        "ACTIVE",
                        List.of("OWNER"),
                        List.of("audit:read", "roles:manage", "workspace:read")
                ));

        mockMvc.perform(get(PATH, WORKSPACE_ID)
                        .with(jwt().jwt(token ->
                                token.subject(USER_ID.toString())
                        )))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.workspaceId")
                        .value(WORKSPACE_ID.toString()))
                .andExpect(jsonPath("$.membershipStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.roleCodes.length()").value(1))
                .andExpect(jsonPath("$.roleCodes[0]").value("OWNER"))
                .andExpect(jsonPath("$.permissions.length()").value(3))
                .andExpect(jsonPath("$.permissions[0]").value("audit:read"))
                .andExpect(jsonPath("$.permissions[1]").value("roles:manage"))
                .andExpect(jsonPath("$.permissions[2]").value("workspace:read"));

        verify(accessQueryService).getMyAccess(USER_ID, WORKSPACE_ID);
    }

    @Test
    void shouldTakeIdentityFromJwtOnlyAndIgnoreClientSuppliedIdentity()
            throws Exception {
        when(accessQueryService.getMyAccess(USER_ID, WORKSPACE_ID))
                .thenReturn(new WorkspaceAccessSnapshot(
                        WORKSPACE_ID,
                        "ACTIVE",
                        List.of("MEMBER"),
                        List.of("workspace:read")
                ));

        mockMvc.perform(get(PATH, WORKSPACE_ID)
                        .queryParam("userId", OTHER_USER_ID.toString())
                        .header("X-User-Id", OTHER_USER_ID.toString())
                        .with(jwt().jwt(token ->
                                token.subject(USER_ID.toString())
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleCodes[0]").value("MEMBER"));

        verify(accessQueryService).getMyAccess(USER_ID, WORKSPACE_ID);
        verify(accessQueryService, never()).getMyAccess(OTHER_USER_ID, WORKSPACE_ID);
    }

    @Test
    void shouldRejectUnauthenticatedRequest() throws Exception {
        mockMvc.perform(get(PATH, WORKSPACE_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verify(accessQueryService, never()).getMyAccess(any(), any());
    }

    @Test
    void shouldRejectInvalidJwtSubjectWithoutCallingTheService()
            throws Exception {
        mockMvc.perform(get(PATH, WORKSPACE_ID)
                        .with(jwt().jwt(token ->
                                token.subject("not-a-uuid")
                        )))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        verify(accessQueryService, never()).getMyAccess(any(), any());
    }

    @Test
    void shouldReturnUnifiedForbiddenWhenAccessIsDenied() throws Exception {
        when(accessQueryService.getMyAccess(USER_ID, WORKSPACE_ID))
                .thenThrow(new WorkspaceAccessDeniedException());

        mockMvc.perform(get(PATH, WORKSPACE_ID)
                        .with(jwt().jwt(token ->
                                token.subject(USER_ID.toString())
                        )))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }
}
