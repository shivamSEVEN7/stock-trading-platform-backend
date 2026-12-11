package com.trading.userservice.dto;


import java.util.List;

public record LoginResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        String userId,
        String username,
        List<SessionInfo> activeSessions
) {}