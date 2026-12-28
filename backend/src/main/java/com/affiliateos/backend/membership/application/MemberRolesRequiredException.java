package com.affiliateos.backend.membership.application;

public class MemberRolesRequiredException extends RuntimeException {

    public MemberRolesRequiredException() {
        super("A workspace member must have at least one role.");
    }
}
