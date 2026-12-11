package com.trading.userservice.repository;

import com.trading.userservice.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /**
     * Fetch refresh token with PESSIMISTIC_WRITE lock.
     * Blocks concurrent requests until transaction completes.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT rt FROM RefreshToken rt
        WHERE rt.hashedRefreshToken = :hashedToken
          AND rt.revoked = false
          AND rt.expiry > :now
    """)
    Optional<RefreshToken> findByHashWithLock(
            @Param("hashedToken") String hashedToken,
            @Param("now") Instant now
    );

    Optional<RefreshToken> findByHashedRefreshTokenAndRevokedFalseAndExpiryAfter(String hashedToken, Instant now);

    @Query("""
        SELECT rt FROM RefreshToken rt
        WHERE rt.session.sessionId = :sessionId
          AND rt.revoked = false
          AND rt.expiry > :now
    """)
    Optional<RefreshToken> findActiveBySessionId(@Param("sessionId") String sessionId, @Param("now") Instant now);

    /**
     * Set replacedBy on the old token after rotation.
     */
    @Query("""
        UPDATE RefreshToken t
        SET t.replacedBy = :newToken, t.updatedAt = :now
        WHERE t.hashedRefreshToken = :hash
    """)
    void setReplacedBy(
            @Param("hash") String hash,
            @Param("newToken") RefreshToken newToken,
            @Param("now") Instant now
    );
}