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
public class UserLifecycleEvent {

    private String eventId;
    private String userId;
    private String email;
    private String firstName;
    private String lastName;
    private String eventType; // USER_REGISTERED, USER_UPDATED, USER_DELETED
    private Instant timestamp;
}