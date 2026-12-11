package com.trading.userservice.service;

import com.trading.userservice.dto.LoginRequest;
import com.trading.userservice.dto.LoginResponse;
import com.trading.userservice.dto.RegisterRequest;
import com.trading.userservice.dto.RegisterResponse;
import com.trading.userservice.entity.Session;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;

public interface AuthService {

    RegisterResponse registerUser(RegisterRequest request);

    LoginResult loginUser(LoginRequest request, HttpServletRequest http);

    RefreshResult refreshToken(String refreshToken, String sessionId, Instant now);

    void logout(String sessionId, Instant now);

    String generateAccessToken(String userId, String username, String role);

    public record LoginResult(LoginResponse response, String rawRefreshToken, Duration refreshTtl, String sessionId, Duration sessionTtl) {}

    public record RefreshResult(LoginResponse response, String rawRefreshToken, Duration refreshTtl, Duration sessionTtl) {}
}