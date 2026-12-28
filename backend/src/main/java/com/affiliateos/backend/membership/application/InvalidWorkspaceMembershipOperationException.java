package com.affiliateos.backend.membership.application;

public class InvalidWorkspaceMembershipOperationException
        extends RuntimeException {

    public InvalidWorkspaceMembershipOperationException() {
        super("Workspace membership operation is not allowed in the current state.");
    }
}
