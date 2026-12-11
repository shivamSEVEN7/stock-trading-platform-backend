package com.tradely.notificationservice.enums;

public enum NotificationCategory {
    SECURITY,        // Always delivered: email + in-app, ignores DND/prefs
    TRANSACTIONAL,   // In-app always; email if emailEnabled && transactionalEnabled
    ALERT,           // Delivered if channel toggle && alertsEnabled
    PROMOTIONAL      // Only if promotionalEnabled && channel toggle
}