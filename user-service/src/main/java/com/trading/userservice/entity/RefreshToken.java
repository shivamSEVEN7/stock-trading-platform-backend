package com.trading.userservice.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "refresh_token",
        indexes = {
                @Index(name = "idx_refresh_token_user", columnList = "user_id"),
                @Index(name = "idx_refresh_token_session", columnList = "session_id")
        }
)
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@Builder
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long refreshTokenId;

    @Column(nullable = false, unique = true, length = 64)
    private String hashedRefreshToken;

    @Column(nullable = false)
    private Instant expiry;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "session_id",
            referencedColumnName = "sessionId",
            nullable = false
    )
    private Session session;

    private Instant rotatedAt;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaced_by_id", unique = true)
    private RefreshToken replacedBy;

    @Builder.Default
    @Column(nullable = false)
    private boolean revoked = false;

    private Instant revokedAt;

    @Builder.Default
    @Column(nullable = false)
    private boolean used = false;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;


    public boolean isExpired() {
        return expiry == null || !Instant.now().isBefore(expiry);
    }

    /**
     * Token is eligible for normal rotation (Flow 3):
     * not revoked, not used (not rotated yet), not expired.
     */
    public boolean isValidForRotation() {
        return !revoked && !used && !isExpired();
    }

    /**
     * Token has been rotated (used) but not revoked - candidate for grace retry (Flow 4).
     * Actual grace check is done via Redis key existence (rt:grace:<hash>).
     */
    public boolean isRotatedButNotRevoked() {
        return !revoked && used && !isExpired();
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }
}