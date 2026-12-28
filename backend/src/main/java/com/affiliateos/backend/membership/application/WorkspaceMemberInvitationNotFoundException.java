package com.affiliateos.backend.membership.application;

public class WorkspaceMemberInvitationNotFoundException
        extends RuntimeException {

    public WorkspaceMemberInvitationNotFoundException() {
        super("Workspace member invitation was not found.");
    }
}
