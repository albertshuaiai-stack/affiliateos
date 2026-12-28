package com.affiliateos.backend.membership.application;

import java.util.Objects;

public class WorkspaceMemberInvitationNotAvailableException
        extends RuntimeException {

    public enum Reason {
        WORKSPACE_NOT_FOUND,
        WORKSPACE_NOT_ACTIVE,
        INVITED_USER_NOT_FOUND,
        INVITED_USER_NOT_ACTIVE,
        TARGET_MEMBERSHIP_NOT_ELIGIBLE
    }

    private final Reason reason;

    public WorkspaceMemberInvitationNotAvailableException(Reason reason) {
        super("The invitation request cannot be completed.");
        this.reason = Objects.requireNonNull(reason, "Reason cannot be null.");
    }

    public Reason getReason() {
        return reason;
    }
}
