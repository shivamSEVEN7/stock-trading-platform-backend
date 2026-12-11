package com.tradely.notificationservice.service;

import com.tradely.notificationservice.entity.Notification;

public interface NotificationSender {

    // Primary method for email (needs to, subject, body)
    default void send(String to, String subject, String body) throws Exception {
        throw new UnsupportedOperationException("Use send(Notification) instead");
    }

    // Primary method for in-app (uses notification entity)
    default void send(Notification notification) throws Exception {
        throw new UnsupportedOperationException("Use send(String, String, String) instead");
    }

    String getChannel();
}