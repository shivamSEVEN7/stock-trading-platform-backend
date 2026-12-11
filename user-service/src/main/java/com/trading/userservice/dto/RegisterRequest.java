package com.trading.userservice.dto;

import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

public record RegisterRequest(

        @NotBlank
        @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9]{2,29}$",
                message = "Username must be 3-30 characters, start with a letter, and contain only letters and numbers")
        String username,

        @NotBlank @Size(max = 50)
        String firstName,
        @NotBlank @Size(max = 50)
        String lastName,
        @NotNull
        LocalDate dateOfBirth,

        @NotBlank @Email @Size(max = 255)
        String email,

        @NotBlank
        @Pattern(
                regexp = "^[6-9][0-9]{9}$",
                message = "Enter a valid 10-digit Indian mobile number"
        )
        String phone,

        @NotBlank @Size(min = 8, max = 72, message = "Password must be 8-72 characters")
        String password
) {}
