package com.trading.userservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;


public record LoginRequest(

        @NotBlank(message = "Username, email or phone is required")
        @Size(max = 255, message = "Identifier is too long")
        String identifier,
        @NotBlank(message = "Password is required")
        @Size(max = 72, message = "Password is too long")
        String password,
        Boolean rememberMe
) {}