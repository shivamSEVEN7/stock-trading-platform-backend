package com.trading.userservice.messaging;

import com.trading.userservice.entity.OutboxEvent;
import com.trading.userservice.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxPublisher {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    // Maximum retries before giving up (will be handled by DLQ in consumer)
    private static final int MAX_RETRIES = 10;
    // Batch size per polling cycle
    private static final int BATCH_SIZE = 100;

    @Scheduled(fixedDelay = 5000) // Every 5 seconds
    @Transactional
    public void publishUnpublishedEvents() {
        List<OutboxEvent> events = outboxEventRepository.findUnpublishedEventsWithRetryLimit(MAX_RETRIES);

        if (events.isEmpty()) {
            return;
        }

        // Limit batch size
        if (events.size() > BATCH_SIZE) {
            events = events.subList(0, BATCH_SIZE);
        }

        for (OutboxEvent event : events) {
            try {
                publishEvent(event);
            } catch (Exception e) {
                log.error("Failed to publish outbox event {}: {}", event.getEventId(), e.getMessage());
                event.setRetryCount(event.getRetryCount() + 1);
                event.setLastError(e.getMessage());
                // Save retry count and error, will retry on next cycle
                outboxEventRepository.save(event);
            }
        }
    }

    private void publishEvent(OutboxEvent event) {
        CompletableFuture<SendResult<String, String>> future = kafkaTemplate.send(
                event.getTopic(),
                event.getEventKey(),
                event.getPayload()
        );
        // Block and wait for acknowledgment

        SendResult<String, String> result = future.join();


        // Mark as published only after successful ack
        event.setPublished(true);
        event.setPublishedAt(Instant.now());
        outboxEventRepository.save(event);

        log.info("Published outbox event {} to topic {} | partition={} offset={}",
                event.getEventId(),
                event.getTopic(),
                result.getRecordMetadata().partition(),
                result.getRecordMetadata().offset());
    }
}