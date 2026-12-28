package com.affiliateos.backend.authorization.application;

import com.affiliateos.backend.authorization.infrastructure.WorkspaceAuthorizationRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceAuthorizationServiceTests {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID WORKSPACE_ID = UUID.randomUUID();
    private static final String PERMISSION_CODE = "workspace:read";

    @Mock
    private WorkspaceAuthorizationRepository authorizationRepository;

    private WorkspaceAuthorizationService service;

    @BeforeEach
    void setUp() {
        service = new WorkspaceAuthorizationService(authorizationRepository);
    }

    @Test
    void shouldAllowWhenRepositoryConfirmsPermission() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenReturn(true);

        assertDoesNotThrow(() ->
                service.requirePermission(USER_ID, WORKSPACE_ID, PERMISSION_CODE)
        );

        verify(authorizationRepository).existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        );
    }

    @Test
    void shouldDenyWhenRepositoryFindsNoMatchingPermission() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenReturn(false);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldDenyWhenUserIdIsNull() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        null, WORKSPACE_ID, PERMISSION_CODE
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldDenyWhenWorkspaceIdIsNull() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, null, PERMISSION_CODE
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldDenyWhenPermissionCodeIsNull() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, null
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldDenyWhenPermissionCodeIsBlank() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, "   "
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldPropagateRepositoryFailureWithoutGrantingAccess() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenThrow(new IllegalStateException("Database unavailable"));

        assertThrows(
                IllegalStateException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }
}
