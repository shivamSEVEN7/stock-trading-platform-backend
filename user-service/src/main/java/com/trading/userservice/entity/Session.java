package com.trading.userservice.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "user_sessions")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Session {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false)
    private String sessionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    private String deviceType;

    private String deviceInfo;

    private String ipAddress;

    private boolean rememberMe = false;

    private boolean active = true;

    @Column(nullable = false)
    private Instant expiry;

    private Instant createdAt;

    private Instant lastUsedAt;

    private Instant revokedAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();

        createdAt = now;
        lastUsedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        lastUsedAt = Instant.now();
    }
}