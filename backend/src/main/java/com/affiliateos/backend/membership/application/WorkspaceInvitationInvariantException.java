package com.affiliateos.backend.membership.application;

import java.util.Objects;

public class WorkspaceInvitationInvariantException
        extends RuntimeException {

    public enum InvariantReason {
        INVITED_MEMBERSHIP_HAS_ROLES,
        DEFAULT_MEMBER_ROLE_MISSING,
        INVITATION_ID_NOT_GENERATED
    }

    private final InvariantReason reason;

    public WorkspaceInvitationInvariantException(InvariantReason reason) {
        super("Workspace invitation invariant violated.");
        this.reason = Objects.requireNonNull(reason, "Reason cannot be null.");
    }

    public InvariantReason getReason() {
        return reason;
    }
}
