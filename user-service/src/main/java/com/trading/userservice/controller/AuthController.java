package com.trading.userservice.controller;

import com.trading.userservice.dto.*;
import com.trading.userservice.exception.RefreshTokenRotationException;
import com.trading.userservice.service.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {

    private final AuthService authService;

    @Value("${refresh-token.expiry-long}")
    private long refreshTokenExpiration;

    @Value("${refresh-token.expiry-short}")
    private long refreshTokenShortExpiration;

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<RegisterResponse>> register(@Valid @RequestBody RegisterRequest request) {
        RegisterResponse data = authService.registerUser(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Registration successful", data));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest http,
            HttpServletResponse response) {

        AuthService.LoginResult result = authService.loginUser(request, http);

        ResponseCookie refreshTokenCookie = buildRefreshCookie(result.rawRefreshToken(), result.refreshTtl(), request.rememberMe());
        ResponseCookie sessionIdCookie = buildSessionCookie(result.sessionId(), result.sessionTtl(), request.rememberMe());

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookie.toString())
                .header(HttpHeaders.SET_COOKIE, sessionIdCookie.toString())
                .body(ApiResponse.ok("Login successful", result.response()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<LoginResponse>> refresh(
            HttpServletRequest request,
            HttpServletResponse response) {

        String refreshToken = extractCookie(request, "refreshToken");
        String sessionId = extractCookie(request, "sessionId");

        if (refreshToken == null || sessionId == null) {
            log.warn("Refresh attempt missing cookies");
            clearAuthCookies(response);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.failure("Refresh token or session ID missing", createErrorDetails(HttpStatus.UNAUTHORIZED, "MISSING_COOKIES", "/api/auth/refresh")));
        }

        try {
            Instant now = Instant.now();
            AuthService.RefreshResult result = authService.refreshToken(refreshToken, sessionId, now);

            ResponseCookie newRefreshCookie = buildRefreshCookie(result.rawRefreshToken(), result.refreshTtl(), true);
            ResponseCookie newSessionCookie = buildSessionCookie(sessionId, result.sessionTtl(), true);

            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, newRefreshCookie.toString())
                    .header(HttpHeaders.SET_COOKIE, newSessionCookie.toString())
                    .body(ApiResponse.ok("Token refreshed", result.response()));

        } catch (RefreshTokenRotationException e) {
            log.warn("Refresh token rotation failed: {}", e.getMessage());
            clearAuthCookies(response);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.failure(e.getMessage(), createErrorDetails(HttpStatus.UNAUTHORIZED, "TOKEN_ROTATION_FAILED", "/api/auth/refresh")));
        } catch (Exception e) {
            log.error("Unexpected error during token refresh", e);
            clearAuthCookies(response);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.failure("Token refresh failed", createErrorDetails(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "/api/auth/refresh")));
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            HttpServletRequest request,
            HttpServletResponse response) {

        String sessionId = extractCookie(request, "sessionId");
        Instant now = Instant.now();

        authService.logout(sessionId, now);
        clearAuthCookies(response);

        return ResponseEntity.ok(ApiResponse.ok("Logged out successfully", null));
    }

    private ResponseCookie buildRefreshCookie(String token, Duration ttl, boolean rememberMe) {
        return ResponseCookie.from("refreshToken", token)
                .httpOnly(true)
                .secure(false)
                .path("/")
                .maxAge(rememberMe ? ttl : Duration.ofSeconds(-1))
                .sameSite("lax")
                .build();
    }

    private ResponseCookie buildSessionCookie(String sessionId, Duration ttl, boolean rememberMe) {
        return ResponseCookie.from("sessionId", sessionId)
                .httpOnly(true)
                .secure(false)
                .path("/")
                .maxAge(rememberMe ? ttl : Duration.ofSeconds(-1))
                .sameSite("lax")
                .build();
    }

    private String extractCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;
        return Arrays.stream(request.getCookies())
                .filter(c -> name.equals(c.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }

    private void clearAuthCookies(HttpServletResponse response) {
        ResponseCookie clearRefresh = ResponseCookie.from("refreshToken", "")
                .httpOnly(true)
                .secure(false)
                .path("/")
                .maxAge(0)
                .sameSite("lax")
                .build();

        ResponseCookie clearSession = ResponseCookie.from("sessionId", "")
                .httpOnly(true)
                .secure(false)
                .path("/")
                .maxAge(0)
                .sameSite("lax")
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, clearRefresh.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, clearSession.toString());
    }

    private ErrorDetails createErrorDetails(HttpStatus status, String code, String path) {
        return new ErrorDetails(status.value(), code, path, null);
    }

}