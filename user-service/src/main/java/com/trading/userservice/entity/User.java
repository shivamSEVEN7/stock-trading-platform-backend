package com.trading.userservice.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.NoArgsConstructor;
import java.time.Instant;
import java.time.LocalDate;

import lombok.Getter;
import lombok.Setter;


@Entity
@Table(name = "users")   // "user" is a reserved word in PostgreSQL
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String userId;

    @Column(nullable = false, length = 100)
    private String firstName;
    @Column(nullable = false, length = 100)
    private String lastName;
    @Column(nullable = false)
    private LocalDate dateOfBirth;
    @NotBlank
    @Pattern(regexp = "^[a-z][a-z0-9]{2,29}$",
            message = "Username must be 3-30 characters, start with a letter, and contain only letters and numbers")
    @Column(nullable = false, unique = true, length = 30, updatable = false)
    private String username;
    @Email
    @NotBlank
    @Column(nullable = false, unique = true, length = 255)
    private String email;
    @NotBlank
    @Pattern(regexp = "^\\+91[6-9][0-9]{9}$")
    @Column(unique = true, length = 13, nullable = false)
    private String phone;

    @Column(nullable = false, length = 100)
    private String password;     // BCrypt hash

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role = Role.USER;

    @Enumerated(EnumType.STRING)
    private AccountStatus accountStatus = AccountStatus.ACTIVE;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
