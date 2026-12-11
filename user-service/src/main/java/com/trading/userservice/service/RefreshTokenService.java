package com.trading.userservice.service;

import com.trading.userservice.entity.RefreshToken;
import com.trading.userservice.entity.Session;

import java.time.Instant;
import java.util.Optional;

public interface RefreshTokenService {
    RefreshToken generateRefreshToken(String rawToken, String username, Session session);

    /**
     * Rotates a refresh token: validates the old token, creates a new one,
     * atomically revokes the old token via conditional UPDATE, and returns the new token
     * along with the raw token value (for setting in HttpOnly cookie).
     * Throws exception if rotation fails (concurrent use, expired, revoked, etc.)
     */
    /**
     * Rotates a refresh token with grace retry support using AES-256-GCM encryption.
     * Implements process.txt specification:
     * - Conditional UPDATE to mark old token rotated (DB is source of truth)
     * - Redis grace memo: key = grace:{hash(RT1)}, value = AES-GCM(raw RT2) with sessionId as AAD
     * - Grace retry: read from Redis, decrypt with sessionId AAD, return RT2 (no new rotation)
     * - Replay attack: revoke session if grace memo missing/decryption failed or grace period expired
     *
     * @param rawRefreshToken The raw refresh token from client
     * @param sessionId The session ID
     * @param now Current timestamp
     * @return RotationResult with new token and raw token value
     */
    RotationResult rotateRefreshToken(String rawRefreshToken, String sessionId, Instant now);

    /**
     * Revokes all active refresh tokens for a session (used on logout or replay attack).
     * Runs in REQUIRES_NEW transaction to ensure revocation persists even if caller rolls back.
     */
    void revokeAllTokensForSession(String sessionId, Instant now);

    /**
     * Finds an active (non-revoked, non-expired) refresh token for a session.
     */
    Optional<RefreshToken> findActiveBySessionId(String sessionId, Instant now);

    /**
     * Saves a refresh token (used during login to persist the initial token).
     */
    RefreshToken saveRefreshToken(RefreshToken refreshToken);

    public record RotationResult(RefreshToken refreshToken, String rawToken) {}
}
