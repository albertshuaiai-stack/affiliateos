package com.affiliateos.backend.membership.application;

public class InvalidWorkspaceRoleException extends RuntimeException {

    public InvalidWorkspaceRoleException() {
        super("One or more role codes are invalid.");
    }
}
