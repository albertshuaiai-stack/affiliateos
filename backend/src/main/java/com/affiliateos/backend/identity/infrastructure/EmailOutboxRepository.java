package com.affiliateos.backend.identity.infrastructure;

import com.affiliateos.backend.identity.domain.EmailOutboxMessage;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EmailOutboxRepository
        extends JpaRepository<EmailOutboxMessage, UUID> {
}
