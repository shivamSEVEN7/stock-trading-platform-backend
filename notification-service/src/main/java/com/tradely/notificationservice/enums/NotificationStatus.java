package com.tradely.notificationservice.enums;

public enum NotificationStatus {
    PENDING,   // Queued for delivery
    RETRY,     // Failed, will retry with backoff
    SENT,      // Successfully delivered
    FAILED,    // Max retries exhausted
    SKIPPED    // Blocked by preferences/DND
}