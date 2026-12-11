package com.trading.userservice.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trading.userservice.config.KafkaTopicConfig;
import com.trading.userservice.entity.OutboxEvent;
import com.trading.userservice.event.UserRegisteredEvent;
import com.trading.userservice.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class UserEventPublisher {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    // ===============================
    // Lifecycle Events (user.lifecycle)
    // ===============================
    @Transactional
    public void publishUserRegistered(UserRegisteredEvent event) {
        saveToOutbox(KafkaTopicConfig.USER_LIFECYCLE_TOPIC, event.userId(), event);
    }

    @Transactional
    public void publishUserUpdated(String userId, String email, String firstName, String lastName) {
        UserUpdatedEvent event = new UserUpdatedEvent(
                UUID.randomUUID().toString(),
                userId,
                email,
                firstName,
                lastName,
                Instant.now()
        );
        saveToOutbox(KafkaTopicConfig.USER_LIFECYCLE_TOPIC, userId, event);
    }

    @Transactional
    public void publishUserDeleted(String userId) {
        UserDeletedEvent event = new UserDeletedEvent(
                UUID.randomUUID().toString(),
                userId,
                Instant.now()
        );
        saveToOutbox(KafkaTopicConfig.USER_LIFECYCLE_TOPIC, userId, event);
    }

    // ===============================
    // Security Events (user.security)
    // ===============================
    @Transactional
    public void publishUserLoggedIn(String userId, String username, String deviceType,
                                     String deviceInfo, String ipAddress, boolean rememberMe) {
        UserLoggedInEvent event = new UserLoggedInEvent(
                UUID.randomUUID().toString(),
                userId,
                username,
                deviceType,
                deviceInfo,
                ipAddress,
                rememberMe,
                Instant.now()
        );
        saveToOutbox(KafkaTopicConfig.USER_SECURITY_TOPIC, userId, event);
    }

    @Transactional
    public void publishUserPasswordChanged(String userId, String username) {
        UserPasswordChangedEvent event = new UserPasswordChangedEvent(
                UUID.randomUUID().toString(),
                userId,
                username,
                Instant.now()
        );
        saveToOutbox(KafkaTopicConfig.USER_SECURITY_TOPIC, userId, event);
    }

    private void saveToOutbox(String topic, String key, Object event) {
        try {
            String payload = objectMapper.writeValueAsString(event);
            String eventId = extractEventId(event);

            // Idempotency: skip if already exists
            if (outboxEventRepository.existsByEventId(eventId)) {
                log.debug("Outbox event {} already exists, skipping", eventId);
                return;
            }

            OutboxEvent outboxEvent = OutboxEvent.builder()
                    .eventId(eventId)
                    .topic(topic)
                    .eventKey(key)
                    .payload(payload)
                    .published(false)
                    .build();

            outboxEventRepository.save(outboxEvent);
            log.debug("Saved event {} to outbox for topic {}", eventId, topic);

        } catch (JsonProcessingException e) {
            log.error("Failed to serialize event for outbox: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to serialize event for outbox", e);
        }
    }

    private String extractEventId(Object event) {
        try {
            // Try to get eventId field via reflection (works for records with eventId as first field)
            return (String) event.getClass().getRecordComponents()[0].getAccessor().invoke(event);
        } catch (Exception e) {
            // Fallback: generate new UUID
            return UUID.randomUUID().toString();
        }
    }

    // ===============================
    // Lifecycle Event Records
    // ===============================
    public record UserUpdatedEvent(
            String eventId,
            String userId,
            String email,
            String firstName,
            String lastName,
            Instant timestamp
    ) {}

    public record UserDeletedEvent(
            String eventId,
            String userId,
            Instant timestamp
    ) {}

    // ===============================
    // Security Event Records
    // ===============================
    public record UserLoggedInEvent(
            String eventId,
            String userId,
            String username,
            String deviceType,
            String deviceInfo,
            String ipAddress,
            boolean rememberMe,
            Instant timestamp
    ) {}

    public record UserPasswordChangedEvent(
            String eventId,
            String userId,
            String username,
            Instant timestamp
    ) {}
}