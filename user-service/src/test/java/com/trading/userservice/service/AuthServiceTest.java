package com.trading.userservice.service;

import com.trading.userservice.dto.LoginRequest;
import com.trading.userservice.dto.LoginResponse;
import com.trading.userservice.dto.RegisterRequest;
import com.trading.userservice.dto.RegisterResponse;
import com.trading.userservice.entity.RefreshToken;
import com.trading.userservice.entity.Role;
import com.trading.userservice.entity.Session;
import com.trading.userservice.entity.User;
import com.trading.userservice.exception.RefreshTokenRotationException;
import com.trading.userservice.repository.SessionRepository;
import com.trading.userservice.repository.UserRepository;
import com.trading.userservice.security.jwt.JwtUtil;
import com.trading.userservice.security.service.UserDetailsImplementation;
import com.trading.userservice.utility.ClientInfoUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@org.mockito.junit.jupiter.MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private ClientInfoUtil clientInfoUtil;
    @Mock
    private SessionRepository sessionRepository;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private RefreshTokenService refreshTokenService;

    private AuthServiceImplementation service;
    private User testUser;
    private Session testSession;
    private String rawRefreshToken = "raw-refresh-token";

    @BeforeEach
    void setUp() {
        service = new AuthServiceImplementation(
                userRepository, passwordEncoder, authenticationManager,
                clientInfoUtil, sessionRepository, jwtUtil, refreshTokenService
        );

        testUser = new User();
        testUser.setUserId(UUID.randomUUID().toString());
        testUser.setUsername("testuser");
        testUser.setEmail("test@example.com");
        testUser.setPassword("encoded-password");
        testUser.setRole(Role.USER);
        testUser.setAccountStatus(com.trading.userservice.entity.AccountStatus.ACTIVE);

        testSession = new Session();
        testSession.setSessionId("session-123");
        testSession.setUser(testUser);
        testSession.setExpiry(Instant.now().plusSeconds(86400));

        // Common mocks
        when(clientInfoUtil.getDeviceType(any())).thenReturn("Desktop");
        when(clientInfoUtil.getClientDeviceInfo(any())).thenReturn("Chrome on Windows");
        when(clientInfoUtil.getClientIpAddress(any())).thenReturn("127.0.0.1");
        when(passwordEncoder.encode(anyString())).thenReturn("encoded-password");
        when(jwtUtil.generateToken(anyString(), anyString(), anyString())).thenReturn("jwt-access-token");
    }

    // ==================== REGISTER ====================

    @Test
    void registerUser_success_createsUser() {
        RegisterRequest request = new RegisterRequest(
                "newuser", "New", "User", LocalDate.of(1990, 1, 1), "new@example.com", "9876543210", "password123"
        );

        when(userRepository.existsByUsername("newuser")).thenReturn(false);
        when(userRepository.existsByEmail("new@example.com")).thenReturn(false);
        when(userRepository.existsByPhone("+919876543210")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setUserId(UUID.randomUUID().toString());
            return u;
        });

        RegisterResponse response = service.registerUser(request);

        assertThat(response.username()).isEqualTo("newuser");
        assertThat(response.email()).isEqualTo("new@example.com");
        verify(userRepository).save(argThat(u ->
                u.getUsername().equals("newuser") &&
                u.getEmail().equals("new@example.com") &&
                u.getRole() == Role.USER &&
                u.getAccountStatus() == com.trading.userservice.entity.AccountStatus.ACTIVE
        ));
    }

    @Test
    void registerUser_duplicateUsername_throwsConflict() {
        RegisterRequest request = new RegisterRequest(
                "existing", "New", "User", LocalDate.of(1990, 1, 1), "new@example.com", "9876543210", "password123"
        );
        when(userRepository.existsByUsername("existing")).thenReturn(true);

        assertThatThrownBy(() -> service.registerUser(request))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("Username already taken");
    }

    @Test
    void registerUser_duplicateEmail_throwsConflict() {
        RegisterRequest request = new RegisterRequest(
                "newuser", "New", "User", LocalDate.of(1990, 1, 1), "existing@example.com", "9876543210", "password123"
        );
        when(userRepository.existsByUsername("newuser")).thenReturn(false);
        when(userRepository.existsByEmail("existing@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.registerUser(request))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("Email already registered");
    }

    // ==================== LOGIN ====================

    @Test
    void loginUser_success_returnsTokensAndSession() {
        LoginRequest request = new LoginRequest("testuser", "password123", true);
        HttpServletRequest httpRequest = mock(HttpServletRequest.class);

        Authentication auth = mock(Authentication.class);
        UserDetailsImplementation userDetails = mock(UserDetailsImplementation.class);

        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(auth);
        when(auth.getPrincipal()).thenReturn(userDetails);
        when(userDetails.getUser()).thenReturn(testUser);
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(testUser));
        when(sessionRepository.save(any(Session.class))).thenAnswer(inv -> inv.getArgument(0));
        when(refreshTokenService.generateRefreshToken(anyString(), anyString(), any(Session.class)))
                .thenReturn(RefreshToken.builder().hashedRefreshToken("hashed-rt").expiry(testSession.getExpiry()).build());
        when(refreshTokenService.saveRefreshToken(any(RefreshToken.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(refreshTokenService.rotateRefreshToken(anyString(), anyString(), any(Instant.class)))
                .thenReturn(new RefreshTokenService.RotationResult(
                        RefreshToken.builder().hashedRefreshToken("hashed-new-rt").expiry(testSession.getExpiry()).user(testUser).session(testSession).build(),
                        "new-raw-rt"
                ));

        var result = service.loginUser(request, httpRequest);

        assertThat(result.response().accessToken()).isEqualTo("jwt-access-token");
        assertThat(result.rawRefreshToken()).isNotNull();
        assertThat(result.sessionId()).isNotNull();
        assertThat(result.refreshTtl()).isNotNull();
        assertThat(result.sessionTtl()).isNotNull();

        verify(sessionRepository).save(any(Session.class));
        verify(refreshTokenService).generateRefreshToken(anyString(), eq("testuser"), any(Session.class));
    }

    // ==================== REFRESH TOKEN ====================

    @Test
    void refreshToken_success_returnsNewTokens() {
        RefreshToken newRt = RefreshToken.builder()
                .hashedRefreshToken("hashed-new-rt")
                .expiry(Instant.now().plusSeconds(86400))
                .user(testUser)
                .session(testSession)
                .build();

        when(refreshTokenService.rotateRefreshToken(eq(rawRefreshToken), eq(testSession.getSessionId()), any(Instant.class)))
                .thenReturn(new RefreshTokenService.RotationResult(newRt, "new-raw-rt"));
        when(jwtUtil.generateToken(testUser.getUserId(), testUser.getUsername(), "USER"))
                .thenReturn("new-jwt-token");

        var result = service.refreshToken(rawRefreshToken, testSession.getSessionId(), Instant.now());

        assertThat(result.response().accessToken()).isEqualTo("new-jwt-token");
        assertThat(result.rawRefreshToken()).isEqualTo("new-raw-rt");
    }

    @Test
    void refreshToken_rotationFails_propagatesException() {
        when(refreshTokenService.rotateRefreshToken(anyString(), anyString(), any(Instant.class)))
                .thenThrow(new RefreshTokenRotationException("Concurrent refresh detected"));

        assertThatThrownBy(() -> service.refreshToken(rawRefreshToken, testSession.getSessionId(), Instant.now()))
                .isInstanceOf(RefreshTokenRotationException.class)
                .hasMessageContaining("Concurrent refresh detected");
    }

    // ==================== LOGOUT ====================

    @Test
    void logout_callsRevokeAllTokens() {
        service.logout(testSession.getSessionId(), Instant.now());

        verify(refreshTokenService).revokeAllTokensForSession(eq(testSession.getSessionId()), any(Instant.class));
    }

    @Test
    void logout_nullSessionId_noOp() {
        service.logout(null, Instant.now());

        verify(refreshTokenService, never()).revokeAllTokensForSession(anyString(), any(Instant.class));
    }

    // ==================== GENERATE ACCESS TOKEN ====================

    @Test
    void generateAccessToken_delegatesToJwtUtil() {
        String token = service.generateAccessToken("user-id", "username", "USER");

        assertThat(token).isEqualTo("jwt-access-token");
        verify(jwtUtil).generateToken("user-id", "username", "USER");
    }
}