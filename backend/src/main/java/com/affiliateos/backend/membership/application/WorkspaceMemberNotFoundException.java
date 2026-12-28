package com.affiliateos.backend.membership.application;

public class WorkspaceMemberNotFoundException extends RuntimeException {

    public WorkspaceMemberNotFoundException() {
        super("Workspace member was not found.");
    }
}
