package com.affiliateos.backend.membership.application;

public class WorkspaceMemberInvitationNotPendingException
        extends RuntimeException {

    public WorkspaceMemberInvitationNotPendingException() {
        super("Workspace member invitation is no longer pending.");
    }
}
