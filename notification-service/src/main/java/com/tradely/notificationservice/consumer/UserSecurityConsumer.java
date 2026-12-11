package com.tradely.notificationservice.consumer;

import com.tradely.notificationservice.dto.NotificationRequest;
import com.tradely.notificationservice.event.UserSecurityEvent;
import com.tradely.notificationservice.enums.NotificationCategory;
import com.tradely.notificationservice.enums.NotificationPriority;
import com.tradely.notificationservice.service.NotificationProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class UserSecurityConsumer {

    private final NotificationProcessor notificationProcessor;

    @KafkaListener(topics = "user.security")
    public void consume(ConsumerRecord<String, UserSecurityEvent> record, Acknowledgment ack) {
        UserSecurityEvent event = record.value();
        if (event == null || event.getUserId() == null) {
            log.warn("Received null or invalid security event, acknowledging");
            ack.acknowledge();
            return;
        }

        log.info("Processing security event: eventType={}, userId={}, eventId={}",
                event.getEventType(), event.getUserId(), event.getEventId());

        try {
            NotificationRequest request = mapToNotificationRequest(event);
            notificationProcessor.processNotification(request);
            ack.acknowledge();
        } catch (Exception e) {
            log.error("Failed to process security event {}: {}",
                    event.getEventId(), e.getMessage(), e);
            throw e; // Let error handler handle retry/DLQ
        }
    }

    private NotificationRequest mapToNotificationRequest(UserSecurityEvent event) {
        String eventType = event.getEventType();
        NotificationCategory category;
        NotificationPriority priority;
        Map<String, Object> variables;

        switch (eventType) {
            case "USER_LOGGED_IN":
                category = NotificationCategory.SECURITY;
                priority = NotificationPriority.HIGH;
                variables = Map.of(
                        "firstName", event.getUsername(), // using username as firstName fallback
                        "device", event.getDeviceType() != null ? event.getDeviceType() : "Unknown",
                        "ip", event.getIpAddress() != null ? event.getIpAddress() : "Unknown",
                        "timestamp", event.getTimestamp() != null ? event.getTimestamp().toString() : ""
                );
                break;

            case "USER_PASSWORD_CHANGED":
                category = NotificationCategory.SECURITY;
                priority = NotificationPriority.HIGH;
                variables = Map.of(
                        "firstName", event.getUsername(),
                        "timestamp", event.getTimestamp() != null ? event.getTimestamp().toString() : ""
                );
                break;

            default:
                log.warn("Unknown security event type: {}, defaulting to SECURITY/HIGH", eventType);
                category = NotificationCategory.SECURITY;
                priority = NotificationPriority.HIGH;
                variables = Map.of();
        }

        return NotificationRequest.builder()
                .eventId(event.getEventId() != null ? event.getEventId() : UUID.randomUUID().toString())
                .userId(event.getUserId())
                .type(eventType)
                .category(category)
                .priority(priority)
                .variables(variables)
                .build();
    }
}