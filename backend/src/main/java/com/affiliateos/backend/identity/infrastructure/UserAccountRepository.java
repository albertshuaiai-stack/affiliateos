package com.affiliateos.backend.identity.infrastructure;

import com.affiliateos.backend.identity.domain.UserAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository
        extends JpaRepository<UserAccount, UUID> {

    Optional<UserAccount> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /*
     * Must be called inside an active transaction.
     * Email must already be normalized using trim + lowercase(Locale.ROOT).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT u
            FROM UserAccount u
            WHERE u.email = :email
            """)
    Optional<UserAccount> findByEmailForUpdate(
            @Param("email") String email
    );

    /*
     * Used by email verification and resend workflows.
     * Must be called inside an active transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT u
            FROM UserAccount u
            WHERE u.id = :userId
            """)
    Optional<UserAccount> findByIdForUpdate(
            @Param("userId") UUID userId
    );
}
