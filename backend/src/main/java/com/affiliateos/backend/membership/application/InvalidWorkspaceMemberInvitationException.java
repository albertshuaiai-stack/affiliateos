package com.affiliateos.backend.membership.application;

import java.util.Objects;

public class InvalidWorkspaceMemberInvitationException
        extends RuntimeException {

    public enum Reason {
        TOKEN_NOT_FOUND,
        WRONG_USER,
        WRONG_WORKSPACE,
        EXPIRED,
        REVOKED,
        ALREADY_ACCEPTED,
        MEMBERSHIP_NOT_INVITED,
        MEMBERSHIP_HAS_ROLES,
        WORKSPACE_UNAVAILABLE,
        USER_UNAVAILABLE
    }

    private final Reason reason;

    public InvalidWorkspaceMemberInvitationException(Reason reason) {
        super("Workspace member invitation cannot be accepted.");
        this.reason = Objects.requireNonNull(reason, "Reason cannot be null.");
    }

    public Reason getReason() {
        return reason;
    }
}
