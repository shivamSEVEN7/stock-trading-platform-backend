package com.tradely.notificationservice.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Entity
@Table(name = "notification_templates")
@IdClass(NotificationTemplateId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NotificationTemplate {

    @Id
    @Column(name = "type", nullable = false, length = 50)
    private String type;

    @Id
    @Column(name = "channel", nullable = false, length = 10)
    private String channel; // EMAIL, INAPP

    @Column(name = "subject", length = 500)
    private String subject;

    @Column(name = "body", columnDefinition = "text")
    private String body;

    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;
}