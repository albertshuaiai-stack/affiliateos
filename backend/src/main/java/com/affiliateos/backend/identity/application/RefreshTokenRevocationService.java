package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class RefreshTokenRevocationService {

    private final RefreshSessionRepository refreshSessionRepository;

    public RefreshTokenRevocationService(
            RefreshSessionRepository refreshSessionRepository
    ) {
        this.refreshSessionRepository = refreshSessionRepository;
    }

    @Transactional
    public void revokeFamily(UUID familyId) {
        refreshSessionRepository.revokeFamily(familyId, Instant.now());
    }
}
