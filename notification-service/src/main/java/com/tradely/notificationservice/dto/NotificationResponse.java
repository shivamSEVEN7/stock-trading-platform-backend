package com.tradely.notificationservice.dto;

import com.tradely.notificationservice.enums.NotificationCategory;
import com.tradely.notificationservice.enums.NotificationChannel;
import com.tradely.notificationservice.enums.NotificationPriority;
import com.tradely.notificationservice.enums.NotificationStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationResponse {

    private String id;
    private String eventId;
    private String type;
    private NotificationCategory category;
    private NotificationChannel channel;
    private NotificationPriority priority;
    private String title;
    private String body;
    private NotificationStatus status;
    private boolean isRead;
    private Instant createdAt;
    private Instant sentAt;
}