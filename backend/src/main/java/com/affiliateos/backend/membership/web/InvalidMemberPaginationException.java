package com.affiliateos.backend.membership.web;

public class InvalidMemberPaginationException extends RuntimeException {

    public InvalidMemberPaginationException() {
        super("Member pagination parameters are invalid.");
    }
}
