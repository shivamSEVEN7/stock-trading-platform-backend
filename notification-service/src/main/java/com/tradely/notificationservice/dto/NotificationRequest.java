package com.tradely.notificationservice.dto;

import com.tradely.notificationservice.enums.NotificationCategory;
import com.tradely.notificationservice.enums.NotificationPriority;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationRequest {

    private String eventId;
    private String userId;
    private String type;
    private NotificationCategory category;
    private NotificationPriority priority;
    private Map<String, Object> variables;
}