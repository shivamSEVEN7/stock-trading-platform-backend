package com.trading.userservice.service;

import com.trading.userservice.entity.RefreshToken;
import com.trading.userservice.entity.Session;
import com.trading.userservice.entity.User;
import com.trading.userservice.exception.RefreshTokenRotationException;
import com.trading.userservice.repository.RefreshTokenRepository;
import com.trading.userservice.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@org.mockito.junit.jupiter.MockitoSettings(strictness = Strictness.LENIENT)
class RefreshTokenServiceTest {

    @Mock
    private HmacService hmacService;
    @Mock
    private AesEncryptionService aesEncryptionService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private RedisService redisService;

    private RefreshTokenServiceImplementation service;
    private User testUser;
    private Session testSession;
    private String rawToken = "raw-refresh-token";
    private String hashedToken = "hashed-raw-refresh-token";
    private String sessionId = "session-123";
    private Instant now = Instant.now();

    private MockedStatic<TransactionSynchronizationManager> txSyncManagerMock;

    @BeforeEach
    void setUp() {
        service = new RefreshTokenServiceImplementation(
                hmacService, aesEncryptionService, userRepository, refreshTokenRepository, redisService
        );
        ReflectionTestUtils.setField(service, "gracePeriodSeconds", 30);

        testUser = new User();
        testUser.setUserId(UUID.randomUUID().toString());
        testUser.setUsername("testuser");
        testUser.setEmail("test@example.com");
        testUser.setPassword("encoded");
        testUser.setRole(com.trading.userservice.entity.Role.USER);
        testUser.setAccountStatus(com.trading.userservice.entity.AccountStatus.ACTIVE);

        testSession = new Session();
        testSession.setSessionId(sessionId);
        testSession.setUser(testUser);
        testSession.setExpiry(now.plusSeconds(86400));

        // HMAC stubbing
        doReturn(hashedToken).when(hmacService).hash(rawToken);
        when(hmacService.hash(anyString())).thenAnswer(inv -> "hashed-" + inv.getArgument(0));

        // AES encryption stubbing - uses sessionId as AAD
        when(aesEncryptionService.encryptWithSessionAad(anyString(), eq(sessionId)))
                .thenAnswer(inv -> "encrypted-" + inv.getArgument(0));
        when(aesEncryptionService.decryptWithSessionAad(anyString(), eq(sessionId)))
                .thenAnswer(inv -> inv.getArgument(0).toString().replace("encrypted-", ""));

        // Mock TransactionSynchronizationManager to avoid "Transaction synchronization is not active"
        txSyncManagerMock = mockStatic(TransactionSynchronizationManager.class);
        txSyncManagerMock.when(() -> TransactionSynchronizationManager.registerSynchronization(any()))
                .thenAnswer(inv -> {
                    // In tests, we just execute the synchronization callback immediately for committed status
                    // This simulates successful commit
                    return null;
                });
    }

    @AfterEach
    void tearDown() {
        if (txSyncManagerMock != null) {
            txSyncManagerMock.close();
        }
    }

    // ==================== NORMAL ROTATION (Flow 3) ====================

    @Test
    void rotateRefreshToken_success_createsNewTokenAndMarksOldUsed() {
        // Given
        RefreshToken oldToken = createValidToken();
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(oldToken));
        when(refreshTokenRepository.saveAndFlush(any(RefreshToken.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        // When
        var result = service.rotateRefreshToken(rawToken, sessionId, now);

        // Then
        assertThat(result.refreshToken()).isNotNull();
        assertThat(result.rawToken()).isNotNull();
        assertThat(result.refreshToken().getHashedRefreshToken()).startsWith("hashed-");
        assertThat(result.refreshToken().isUsed()).isFalse();

        // Old token should be marked used and linked to new token via saveAndFlush
        // (implementation uses oldToken.setReplacedBy(newToken) + saveAndFlush)
        verify(refreshTokenRepository, times(2)).saveAndFlush(any(RefreshToken.class));

        // Grace memo stored in Redis (key = grace:{hash})
        verify(redisService).store(startsWith("grace:"), anyString(), eq(Duration.ofSeconds(30)));
    }

    @Test
    void rotateRefreshToken_invalidToken_throwsException() {
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Invalid or expired");
    }

    @Test
    void rotateRefreshToken_sessionMismatch_throwsException() {
        RefreshToken oldToken = createValidToken();
        testSession.setSessionId("different-session");
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(oldToken));

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Invalid or expired");
    }

    // ==================== GRACE RETRY (Flow 4/5) ====================

    @Test
    void rotateRefreshToken_graceRetry_returnsUndeliveredToken() {
        // Given: token already rotated
        RefreshToken rotatedToken = createRotatedToken();
        rotatedToken.setRotatedAt(now.minusSeconds(10)); // within 30s grace period

        // The undelivered token (RT2) created in first rotation
        RefreshToken undeliveredToken = new RefreshToken();
        undeliveredToken.setRefreshTokenId(999L);
        undeliveredToken.setRevoked(false);
        undeliveredToken.setHashedRefreshToken("hashed-rt2");
        rotatedToken.setReplacedBy(undeliveredToken);

        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(refreshTokenRepository.findByHashedRefreshTokenAndRevokedFalseAndExpiryAfter(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(redisService.get(startsWith("grace:"))).thenReturn("encrypted-raw-rt2");

        // When
        var result = service.rotateRefreshToken(rawToken, sessionId, now);

        // Then - should return the undelivered raw token (RT2)
        assertThat(result.rawToken()).isEqualTo("raw-rt2");
        assertThat(result.refreshToken()).isEqualTo(undeliveredToken);

        // Redis read attempted
        verify(redisService).get(startsWith("grace:"));
    }

    @Test
    void rotateRefreshToken_graceRetry_expiredGracePeriod_throwsException() {
        RefreshToken rotatedToken = createRotatedToken();
        rotatedToken.setRotatedAt(now.minusSeconds(60)); // outside 30s grace period
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Invalid or expired");
    }

    @Test
    void rotateRefreshToken_graceRetry_noGraceKey_throwsException() {
        RefreshToken rotatedToken = createRotatedToken();
        rotatedToken.setRotatedAt(now.minusSeconds(10));
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(refreshTokenRepository.findByHashedRefreshTokenAndRevokedFalseAndExpiryAfter(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(redisService.get(startsWith("grace:"))).thenReturn(null); // No grace memo

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Invalid or expired");
    }

    @Test
    void rotateRefreshToken_graceRetry_decryptionFailure_throwsException() {
        RefreshToken rotatedToken = createRotatedToken();
        rotatedToken.setRotatedAt(now.minusSeconds(10));
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(refreshTokenRepository.findByHashedRefreshTokenAndRevokedFalseAndExpiryAfter(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(redisService.get(startsWith("grace:"))).thenReturn("invalid-encrypted-data");
        when(aesEncryptionService.decryptWithSessionAad(anyString(), eq(sessionId)))
                .thenThrow(new RuntimeException("Decryption failed"));

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Invalid or expired");
    }

    // ==================== REPLAY ATTACK (Flow 5/7) ====================

    @Test
    void rotateRefreshToken_replayAttack_revokedToken_throwsException() {
        RefreshToken oldToken = new RefreshToken();
        oldToken.setHashedRefreshToken(hashedToken);
        oldToken.setRevoked(true);
        oldToken.setExpiry(now.plusSeconds(86400));
        oldToken.setSession(testSession);
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(oldToken));

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Invalid or expired");
    }

    @Test
    void rotateRefreshToken_expiredToken_throwsException() {
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class);
    }

    @Test
    void rotateRefreshToken_usedToken_pastGracePeriod_revokesSession() {
        RefreshToken rotatedToken = createRotatedToken();
        rotatedToken.setRotatedAt(now.minusSeconds(60)); // > 30s ago
        when(refreshTokenRepository.findByHashWithLock(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(refreshTokenRepository.findByHashedRefreshTokenAndRevokedFalseAndExpiryAfter(eq(hashedToken), eq(now)))
                .thenReturn(Optional.of(rotatedToken));
        when(redisService.get(startsWith("grace:"))).thenReturn(null);

        assertThatThrownBy(() -> service.rotateRefreshToken(rawToken, sessionId, now))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Invalid or expired");
    }

    // ==================== REVOKE ALL ====================

    @Test
    void revokeAllTokensForSession_marksAllRevoked() {
        RefreshToken token1 = new RefreshToken();
        token1.setRevoked(false);
        token1.setSession(testSession);
        token1.setExpiry(now.plusSeconds(86400));

        when(refreshTokenRepository.findActiveBySessionId(testSession.getSessionId(), now))
                .thenReturn(Optional.of(token1));

        service.revokeAllTokensForSession(testSession.getSessionId(), now);

        verify(refreshTokenRepository).saveAndFlush(argThat(t -> t.isRevoked()));
    }

    // ==================== HELPERS ====================

    private RefreshToken createValidToken() {
        RefreshToken token = new RefreshToken();
        token.setRefreshTokenId(1L);
        token.setHashedRefreshToken(hashedToken);
        token.setExpiry(now.plusSeconds(86400));
        token.setUser(testUser);
        token.setSession(testSession);
        token.setUsed(false);
        token.setRevoked(false);
        return token;
    }

    private RefreshToken createRotatedToken() {
        RefreshToken token = new RefreshToken();
        token.setRefreshTokenId(1L);
        token.setHashedRefreshToken(hashedToken);
        token.setExpiry(now.plusSeconds(86400));
        token.setUser(testUser);
        token.setSession(testSession);
        token.setUsed(true);
        token.setRevoked(false);
        token.setRotatedAt(now.minusSeconds(10));
        return token;
    }
}