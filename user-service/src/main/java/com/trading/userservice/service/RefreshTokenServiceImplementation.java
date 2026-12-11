package com.trading.userservice.service;

import com.trading.userservice.entity.RefreshToken;
import com.trading.userservice.entity.Session;
import com.trading.userservice.exception.RefreshTokenRotationException;
import com.trading.userservice.repository.RefreshTokenRepository;
import com.trading.userservice.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class RefreshTokenServiceImplementation implements RefreshTokenService {

    private final HmacService hmacService;
    private final AesEncryptionService aesEncryptionService;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RedisService redisService;

    @PersistenceContext
    private EntityManager entityManager;

    @Value("${refresh-token.grace-period-seconds:30}")
    private int gracePeriodSeconds;

    private static final String GRACE_KEY_PREFIX = "grace:";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Override
    public RefreshToken generateRefreshToken(String rawToken, String username, Session session) {
        String encryptedToken = hmacService.hash(rawToken);
        RefreshToken refreshToken = RefreshToken.builder()
                .hashedRefreshToken(encryptedToken)
                .expiry(session.getExpiry())
                .user(userRepository.findByUsername(username)
                        .orElseThrow(() -> new UsernameNotFoundException("Username not found")))
                .session(session)
                .used(false)
                .revoked(false)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        return refreshToken;
    }

    @Override
    public RefreshToken saveRefreshToken(RefreshToken refreshToken) {
        return refreshTokenRepository.saveAndFlush(refreshToken);
    }

    @Override
    @Transactional
    public RotationResult rotateRefreshToken(String rawRefreshToken, String sessionId, Instant now) {
        String hashedToken = hmacService.hash(rawRefreshToken);

        // 1. Acquire pessimistic lock on RT1 - blocks concurrent requests
        RefreshToken oldToken = refreshTokenRepository
                .findByHashWithLock(hashedToken, now)
                .orElseThrow(() -> new RefreshTokenRotationException("Invalid or expired refresh token"));

        // 2. Verify session (generic error)
        if (!oldToken.getSession().getSessionId().equals(sessionId)) {
            throw new RefreshTokenRotationException("Invalid or expired refresh token");
        }

        // 3. Check if already used (grace retry or replay)
        if (oldToken.isUsed() || oldToken.isRevoked()) {
            return handleAlreadyRotatedToken(hashedToken, sessionId, now);
        }

        // 4. RT1 is valid and unused - we hold the lock, safe to proceed
        // Generate RT2
        String newRawToken = generateSecureToken();
        String newHashedToken = hmacService.hash(newRawToken);

        RefreshToken newToken = RefreshToken.builder()
                .hashedRefreshToken(newHashedToken)
                .expiry(oldToken.getExpiry())
                .user(oldToken.getUser())
                .session(oldToken.getSession())
                .used(false)
                .revoked(false)
                .createdAt(now)
                .updatedAt(now)
                .build();

        newToken = refreshTokenRepository.saveAndFlush(newToken);

        // Mark RT1 as used and link to RT2
        oldToken.setUsed(true);
        oldToken.setRotatedAt(now);
        oldToken.setReplacedBy(newToken);
        oldToken.setUpdatedAt(now);
        refreshTokenRepository.saveAndFlush(oldToken);

        // 5. Store RT2 in Redis BEFORE commit (so it's available if concurrent request arrives)
        String graceKey = GRACE_KEY_PREFIX + hashedToken;
        String encryptedRt2 = aesEncryptionService.encryptWithSessionAad(newRawToken, sessionId);

        boolean redisStored = false;
        try {
            redisService.store(graceKey, encryptedRt2, Duration.ofSeconds(gracePeriodSeconds));
            redisStored = true;
        } catch (Exception e) {
            log.error("Failed to store grace memo in Redis", e);
            throw new RefreshTokenRotationException("Invalid or expired refresh token");
        }

        // 6. Register transaction synchronization for commit/rollback handling
        final boolean finalRedisStored = redisStored;
        final String finalGraceKey = graceKey;

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == TransactionSynchronization.STATUS_ROLLED_BACK && finalRedisStored) {
                    // Rollback: clean up Redis entry we created
                    try {
                        redisService.delete(finalGraceKey);
                        log.debug("Rolled back - deleted grace memo for token");
                    } catch (Exception e) {
                        log.error("Failed to cleanup Redis on rollback", e);
                    }
                } else if (status == TransactionSynchronization.STATUS_COMMITTED) {
                    log.debug("Transaction committed - grace memo persisted in Redis");
                }
            }
        });

        log.info("Refresh token rotated successfully for session {}", sessionId);
        return new RotationResult(newToken, newRawToken);
    }

    /**
     * Handles grace retry (token already rotated) or replay attack.
     * Called without lock since token is already used.
     */
    private RotationResult handleAlreadyRotatedToken(String hashedToken, String sessionId, Instant now) {
        // Fetch current state (no lock needed - token is already rotated)
        RefreshToken currentToken = refreshTokenRepository
                .findByHashedRefreshTokenAndRevokedFalseAndExpiryAfter(hashedToken, now)
                .orElseThrow(() -> new RefreshTokenRotationException("Invalid or expired refresh token"));

        // Check grace period
        if (currentToken.getRotatedAt() != null &&
                Duration.between(currentToken.getRotatedAt(), now).getSeconds() <= gracePeriodSeconds) {

            // Grace retry: read from Redis
            String graceKey = GRACE_KEY_PREFIX + hashedToken;
            String encryptedRt2 = null;
            int maxRetries = 5;
            int retryDelayMs = 50;

            for (int attempt = 0; attempt <= maxRetries; attempt++) {
                encryptedRt2 = redisService.get(graceKey);
                if (encryptedRt2 != null) {
                    break;
                }
                if (attempt < maxRetries) {
                    try {
                        Thread.sleep(retryDelayMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }

            if (encryptedRt2 == null) {
                revokeAllTokensForSession(sessionId, now);
                throw new RefreshTokenRotationException("Invalid or expired refresh token");
            }

            // Decrypt with session ID as AAD
            String undeliveredRawToken;
            try {
                undeliveredRawToken = aesEncryptionService.decryptWithSessionAad(encryptedRt2, sessionId);
            } catch (Exception e) {
                log.error("Failed to decrypt grace memo");
                revokeAllTokensForSession(sessionId, now);
                throw new RefreshTokenRotationException("Invalid or expired refresh token");
            }

            log.info("Grace retry handled for session {}", sessionId);
            return new RotationResult(currentToken.getReplacedBy(), undeliveredRawToken);
        }

        // Replay attack: grace period expired
        revokeAllTokensForSession(sessionId, now);
        throw new RefreshTokenRotationException("Invalid or expired refresh token");
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeAllTokensForSession(String sessionId, Instant now) {
        refreshTokenRepository.findActiveBySessionId(sessionId, now).ifPresent(token -> {
            token.setRevoked(true);
            token.setRevokedAt(now);
            token.setUpdatedAt(now);
            refreshTokenRepository.saveAndFlush(token);
        });
        log.warn("Revoked all tokens for session {} (replay attack or logout)", sessionId);
    }

    @Override
    public Optional<RefreshToken> findActiveBySessionId(String sessionId, Instant now) {
        return refreshTokenRepository.findActiveBySessionId(sessionId, now);
    }

    private String generateSecureToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return bytesToHex(bytes);
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}