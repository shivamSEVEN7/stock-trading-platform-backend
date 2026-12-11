package com.trading.userservice.dto;

public record RegisterResponse(
        String userId,
        String username,
        String email
) {}