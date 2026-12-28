package com.affiliateos.backend.membership.application;

public class InconsistentWorkspaceMembershipException
        extends RuntimeException {

    public InconsistentWorkspaceMembershipException() {
        super("An invited membership must not carry roles.");
    }
}
