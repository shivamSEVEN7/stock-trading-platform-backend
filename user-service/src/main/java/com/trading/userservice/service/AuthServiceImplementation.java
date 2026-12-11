package com.trading.userservice.service;

import com.trading.userservice.dto.*;
import com.trading.userservice.entity.*;
import com.trading.userservice.event.UserRegisteredEvent;
import com.trading.userservice.exception.RefreshTokenRotationException;
import com.trading.userservice.messaging.UserEventPublisher;
import com.trading.userservice.repository.SessionRepository;
import com.trading.userservice.repository.UserRepository;
import com.trading.userservice.security.jwt.JwtUtil;
import com.trading.userservice.security.service.UserDetailsImplementation;
import com.trading.userservice.utility.ClientInfoUtil;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthServiceImplementation implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final ClientInfoUtil clientInfoUtil;
    private final SessionRepository sessionRepository;
    private final JwtUtil jwtUtil;
    private final RefreshTokenService refreshTokenService;
    private final UserEventPublisher userEventPublisher;
    private final MeterRegistry meterRegistry; // final -> injected by Lombok

    private Counter registrationSuccessCounter; // NOT final -> ignored by Lombok
    private Counter registrationFailureCounter;

    @PostConstruct
    public void initMetrics() {
        this.registrationSuccessCounter = Counter.builder("user.registrations")
                .description("Total user registrations")
                .tag("status", "success")
                .register(meterRegistry);

        this.registrationFailureCounter = Counter.builder("user.registrations")
                .description("Total user registrations")
                .tag("status", "failed")
                .register(meterRegistry);
    }

    @Value("${refresh-token.expiry-long}")
    private long refreshTokenExpiration;

    @Value("${refresh-token.expiry-short}")
    private long refreshTokenShortExpiration;

    @Value("${jwt.access-expiry}")
    private long jwtExpiration;

    @Override
    @Transactional
    public RegisterResponse registerUser(RegisterRequest request) {
        try {
            String username = request.username().trim().toLowerCase();
            String email = request.email().trim().toLowerCase();
            String phone = (request.phone() == null || request.phone().isBlank())
                    ? null : normalizePhone(request.phone());

            if (userRepository.existsByUsername(username)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already taken");
            }
            if (userRepository.existsByEmail(email)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
            }
            if (phone != null && userRepository.existsByPhone(phone)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Phone number already registered");
            }

            User user = new User();
            user.setUsername(username);
            user.setFirstName(request.firstName().trim());
            user.setLastName(request.lastName().trim());
            user.setDateOfBirth(request.dateOfBirth());
            user.setEmail(email);
            user.setPhone(phone);
            user.setPassword(passwordEncoder.encode(request.password()));
            user.setRole(Role.USER);
            user.setAccountStatus(AccountStatus.ACTIVE);

            try {
                user = userRepository.save(user);
            } catch (DataIntegrityViolationException e) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Username, email or phone already in use");
            }

            // Publish USER_REGISTERED event to outbox (same transaction)
            UserRegisteredEvent event = new UserRegisteredEvent(
                    UUID.randomUUID().toString(),
                    user.getUserId(),
                    user.getEmail(),
                    user.getFirstName(),
                    user.getLastName(),
                    "USER_REGISTERED",
                    Instant.now()
            );
            userEventPublisher.publishUserRegistered(event);

            registrationSuccessCounter.increment();
            return new RegisterResponse(user.getUserId(), user.getUsername(), user.getEmail());

        } catch (RuntimeException ex) {
            registrationFailureCounter.increment();
            throw ex;
        }
    }

    @Override
    @Transactional
    public LoginResult loginUser(LoginRequest loginRequest, HttpServletRequest request) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(loginRequest.identifier(), loginRequest.password())
            );
            User user = ((UserDetailsImplementation) authentication.getPrincipal()).getUser();

            Session session = Session.builder()
                    .sessionId(UUID.randomUUID().toString())
                    .user(userRepository.findByUsername(user.getUsername())
                            .orElseThrow(() -> new UsernameNotFoundException("Username not found")))
                    .deviceType(clientInfoUtil.getDeviceType(request))
                    .deviceInfo(clientInfoUtil.getClientDeviceInfo(request))
                    .ipAddress(clientInfoUtil.getClientIpAddress(request))
                    .active(true)
                    .rememberMe(loginRequest.rememberMe())
                    .expiry(Instant.now().plusSeconds(loginRequest.rememberMe() ? refreshTokenExpiration : refreshTokenShortExpiration))
                    .build();

            session = sessionRepository.save(session);

            String accessToken = jwtUtil.generateToken(user.getUserId(), user.getUsername(), user.getRole().name());
            String rawRefreshToken = UUID.randomUUID().toString();
            RefreshToken refreshToken = refreshTokenService.generateRefreshToken(rawRefreshToken, user.getUsername(), session);
            refreshToken = refreshTokenService.saveRefreshToken(refreshToken);

            List<Session> activeSessions = sessionRepository.findByUserUserIdAndActiveTrueAndExpiryAfter(user.getUserId(), Instant.now());
            String currentSessionId = session.getSessionId();
            List<SessionInfo> sessionInfos = activeSessions.stream()
                    .map(session1 -> new SessionInfo(
                            session1.getSessionId(),
                            session1.getDeviceType(),
                            session1.getDeviceInfo(),
                            session1.getIpAddress(),
                            session1.getCreatedAt(),
                            session1.getSessionId().equals(currentSessionId)
                    ))
                    .toList();

            LoginResponse loginResponse = new LoginResponse(
                    accessToken,
                    "Bearer",
                    jwtExpiration,
                    user.getUserId(),
                    user.getUsername(),
                    sessionInfos
            );

            Duration refreshTtl = Duration.between(Instant.now(), refreshToken.getExpiry());
            Duration sessionTtl = Duration.between(Instant.now(), session.getExpiry());

            // Publish USER_LOGGED_IN security event
            userEventPublisher.publishUserLoggedIn(
                    user.getUserId(),
                    user.getUsername(),
                    session.getDeviceType(),
                    session.getDeviceInfo(),
                    session.getIpAddress(),
                    loginRequest.rememberMe()
            );

            return new LoginResult(loginResponse, rawRefreshToken, refreshTtl, session.getSessionId(), sessionTtl);

        } catch (Exception e) {
            log.error("Exception occurred in login", e);
            throw e;
        }
    }

    @Override
    @Transactional
    public RefreshResult refreshToken(String refreshToken, String sessionId, Instant now) {
        RefreshTokenService.RotationResult rotationResult = refreshTokenService.rotateRefreshToken(refreshToken, sessionId, now);
        RefreshToken newRefreshToken = rotationResult.refreshToken();
        String newRawRefreshToken = rotationResult.rawToken();

        String newAccessToken = generateAccessToken(
                newRefreshToken.getUser().getUserId(),
                newRefreshToken.getUser().getUsername(),
                newRefreshToken.getUser().getRole().name()
        );

        LoginResponse loginResponse = new LoginResponse(
                newAccessToken,
                "Bearer",
                jwtExpiration,
                newRefreshToken.getUser().getUserId(),
                newRefreshToken.getUser().getUsername(),
                List.of() // Session info not needed on refresh
        );

        Duration refreshTtl = Duration.between(now, newRefreshToken.getExpiry());
        Duration sessionTtl = Duration.between(now, newRefreshToken.getSession().getExpiry());

        return new RefreshResult(loginResponse, newRawRefreshToken, refreshTtl, sessionTtl);
    }

    @Override
    public void logout(String sessionId, Instant now) {
        if (sessionId != null) {
            try {
                refreshTokenService.revokeAllTokensForSession(sessionId, now);
                log.info("Logged out session {}", sessionId);
            } catch (Exception e) {
                log.error("Error revoking tokens on logout for session {}", sessionId, e);
            }
        }
    }

    @Override
    public String generateAccessToken(String userId, String username, String role) {
        return jwtUtil.generateToken(userId, username, role);
    }

    private String normalizePhone(String raw) {
        String value = raw.trim();

        if (value.startsWith("+91")) {
            value = value.substring(3);
        } else if (value.startsWith("91") && value.length() == 12) {
            value = value.substring(2);
        }

        if (!value.matches("[6-9][0-9]{9}")) {
            throw new IllegalArgumentException("Invalid Indian mobile number");
        }

        return "+91" + value;
    }
}