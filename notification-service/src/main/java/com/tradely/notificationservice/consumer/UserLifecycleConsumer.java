package com.tradely.notificationservice.consumer;

import com.tradely.notificationservice.dto.NotificationRequest;
import com.tradely.notificationservice.event.UserLifecycleEvent;
import com.tradely.notificationservice.entity.Recipient;
import com.tradely.notificationservice.entity.UserPreferences;
import com.tradely.notificationservice.enums.NotificationCategory;
import com.tradely.notificationservice.enums.NotificationPriority;
import com.tradely.notificationservice.repository.RecipientRepository;
import com.tradely.notificationservice.repository.UserPreferencesRepository;
import com.tradely.notificationservice.service.NotificationProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.jspecify.annotations.NonNull;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class UserLifecycleConsumer {

    private final NotificationProcessor notificationProcessor;
    private final RecipientRepository recipientRepository;
    private final UserPreferencesRepository preferencesRepository;

    @KafkaListener(topics = "user.lifecycle")
    @Transactional
    public void consume(@Payload(required = false) UserLifecycleEvent event,
                        @Header(KafkaHeaders.RECEIVED_KEY) String key,
                        Acknowledgment ack) {
        log.info("Received an Event in user Service");
        log.info("Key is {}", key);
        log.info("Value is {}", event.getEventType());

        log.info("Event Type is {}", event.getEventType());
        if (event == null || event.getUserId() == null) {
            log.warn("Received null or invalid lifecycle event, acknowledging");
            ack.acknowledge();
            return;
        }

        log.info("Processing lifecycle event: eventType={}, userId={}, eventId={}",
                event.getEventType(), event.getUserId(), event.getEventId());

        try {
            String eventType = event.getEventType();

            // Handle USER_REGISTERED: create recipient and default preferences
            if ("USER_REGISTERED".equals(eventType)) {
                handleUserRegistered(event);
            }

            NotificationRequest request = mapToNotificationRequest(event);
            notificationProcessor.processNotification(request);
            ack.acknowledge();
        } catch (Exception e) {
            log.error("Failed to process lifecycle event {}: {}",
                    event.getEventId(), e.getMessage(), e);
            throw e; // Let error handler handle retry/DLQ
        }
    }

    private void handleUserRegistered(UserLifecycleEvent event) {
        String userId = event.getUserId();

        // Create or update Recipient
        Recipient recipient = recipientRepository.findById(userId)
                .orElse(Recipient.builder().userId(userId).build());

        String fullName = (event.getFirstName() != null ? event.getFirstName() : "") +
                (event.getLastName() != null ? " " + event.getLastName() : "");
        recipient.setName(fullName.trim());
        recipient.setEmail(event.getEmail());
        recipientRepository.save(recipient);

        // Create default UserPreferences if not exists
        // User wants: everything FALSE except emailEnabled = TRUE
        if (!preferencesRepository.existsById(userId)) {
            UserPreferences prefs = UserPreferences.builder()
                    .userId(userId)
                    .emailEnabled(true)       // ONLY this is true
                    .inappEnabled(false)
                    .transactionalEnabled(false)
                    .alertsEnabled(false)
                    .promotionalEnabled(false)
                    .doNotDisturb(false)
                    .build();
            preferencesRepository.save(prefs);
            log.info("Created default preferences for user: {} (emailEnabled=true, all others=false)", userId);
        }

        // DUMMY WELCOME EMAIL - just log, don't actually send
        log.info("=== DUMMY WELCOME EMAIL ===");
        log.info("To: {}", event.getEmail());
        log.info("Subject: Welcome to Tradely!");
        log.info("Body: Hi {}, welcome to Tradely! Your account has been created successfully.", event.getFirstName());
        log.info("=== END DUMMY EMAIL ===");
    }

    private NotificationRequest mapToNotificationRequest(UserLifecycleEvent event) {
        String eventType = event.getEventType();
        NotificationCategory category;
        NotificationPriority priority;
        Map<String, Object> variables;

        switch (eventType) {
            case "USER_REGISTERED":
                category = NotificationCategory.SECURITY;
                priority = NotificationPriority.HIGH;
                variables = Map.of(
                        "firstName", event.getFirstName(),
                        "email", event.getEmail(),
                        "timestamp", event.getTimestamp() != null ? event.getTimestamp().toString() : ""
                );
                break;

            case "USER_UPDATED":
                category = NotificationCategory.SECURITY;
                priority = NotificationPriority.STANDARD;
                variables = Map.of(
                        "firstName", event.getFirstName(),
                        "email", event.getEmail(),
                        "timestamp", event.getTimestamp() != null ? event.getTimestamp().toString() : ""
                );
                break;

            case "USER_DELETED":
                category = NotificationCategory.SECURITY;
                priority = NotificationPriority.STANDARD;
                variables = Map.of(
                        "timestamp", event.getTimestamp() != null ? event.getTimestamp().toString() : ""
                );
                break;

            default:
                log.warn("Unknown lifecycle event type: {}, defaulting to SECURITY/STANDARD", eventType);
                category = NotificationCategory.SECURITY;
                priority = NotificationPriority.STANDARD;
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