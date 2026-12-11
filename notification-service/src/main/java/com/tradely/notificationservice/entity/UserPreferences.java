package com.tradely.notificationservice.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.Instant;

@Entity
@Table(name = "user_preferences")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserPreferences {

    @Id
    @Column(name = "user_id", nullable = false, length = 36)
    private String userId;

    @Column(name = "email_enabled", nullable = false)
    private boolean emailEnabled = true;

    @Column(name = "inapp_enabled", nullable = false)
    private boolean inappEnabled = false;

    @Column(name = "transactional_enabled", nullable = false)
    private boolean transactionalEnabled = true;

    @Column(name = "alerts_enabled", nullable = false)
    private boolean alertsEnabled = true;

    @Column(name = "promotional_enabled", nullable = false)
    private boolean promotionalEnabled = false;

    @Column(name = "do_not_disturb", nullable = false)
    private boolean doNotDisturb = false;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void onSave() {
        this.updatedAt = Instant.now();
    }
}