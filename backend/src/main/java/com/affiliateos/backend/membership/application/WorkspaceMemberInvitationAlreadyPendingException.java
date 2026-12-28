package com.affiliateos.backend.membership.application;

public class WorkspaceMemberInvitationAlreadyPendingException
        extends RuntimeException {

    public WorkspaceMemberInvitationAlreadyPendingException() {
        super("A pending invitation already exists.");
    }
}
