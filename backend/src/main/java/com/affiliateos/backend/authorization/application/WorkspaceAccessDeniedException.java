package com.affiliateos.backend.authorization.application;

import org.springframework.security.access.AccessDeniedException;

public class WorkspaceAccessDeniedException
        extends AccessDeniedException {

    public WorkspaceAccessDeniedException() {
        super("Workspace access denied");
    }
}
