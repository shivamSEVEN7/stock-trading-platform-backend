package com.tradely.notificationservice.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSecurityEvent {

    private String eventId;
    private String userId;
    private String eventType; // USER_LOGGED_IN, USER_PASSWORD_CHANGED
    private String username;
    private String deviceType;
    private String deviceInfo;
    private String ipAddress;
    private Boolean rememberMe;
    private Instant timestamp;
}