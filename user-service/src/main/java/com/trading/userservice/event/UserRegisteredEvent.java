package com.trading.userservice.event;

import java.time.Instant;
public record UserRegisteredEvent(String eventId, String userId, String email, String firstName, String lastName, String eventType, Instant timestamp) {}