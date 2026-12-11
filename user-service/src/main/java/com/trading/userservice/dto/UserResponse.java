package com.trading.userservice.dto;

import com.trading.userservice.entity.AccountStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Getter
@Setter
public class UserResponse {
    private String id;
    private String email;
    private String firstName;
    private String lastName;
    private LocalDate dateOfBirth;
    private AccountStatus status;
    private Instant createdAt;
}
