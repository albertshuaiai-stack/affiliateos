package com.affiliateos.backend.membership.application;

public class LastWorkspaceOwnerProtectionException
        extends RuntimeException {

    public LastWorkspaceOwnerProtectionException() {
        super("Workspace must keep at least one effective owner.");
    }
}
