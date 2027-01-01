package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/**
 * Shared helpers for the 4.7 commission API controllers: the actor is always
 * the JWT subject (never a request parameter; a non-UUID subject is an
 * indistinguishable 403 WORKSPACE_ACCESS_DENIED), permission checks and
 * auditing live in the commission application services, and every response
 * (including GET) is no-store (4.7 §4/§4.3).
 */
final class CommissionWebSupport {

    private CommissionWebSupport() {
    }

    static UUID actor(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }

    static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }

    static <T> ResponseEntity<T> created(T body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }
}
