package com.tradely.notificationservice.service;

import com.tradely.notificationservice.event.SseNotificationEvent;
import com.tradely.notificationservice.entity.Notification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
@Slf4j
public class InAppSender implements NotificationSender {

    // In-memory store of SSE connections (per userId)
    // In production, use Redis-backed broadcaster for multi-instance
    private final Map<String, SseEmitter> sseConnections = new ConcurrentHashMap<>();

    @Override
    public void send(Notification notification) throws Exception {
        // In-app delivery = the notification row itself (already saved with status=SENT by processor)
        // Here we just push a live SSE event to connected clients
        pushSseEvent(notification);
        log.debug("In-app notification sent (stored in DB) for eventId: {}", notification.getEventId());
    }

    private void pushSseEvent(Notification notification) {
        SseEmitter emitter = sseConnections.get(notification.getUserId());
        if (emitter != null) {
            SseNotificationEvent event = SseNotificationEvent.builder()
                    .id(notification.getId())
                    .title(notification.getTitle())
                    .createdAt(notification.getCreatedAt())
                    .build();
            try {
                emitter.send(SseEmitter.event().name("notification").data(event));
            } catch (IOException e) {
                log.warn("Failed to push SSE event to user {}, removing connection", notification.getUserId());
                sseConnections.remove(notification.getUserId());
            }
        }
    }

    public void registerSseConnection(String userId, SseEmitter emitter) {
        sseConnections.put(userId, emitter);
        log.debug("Registered SSE connection for user: {}", userId);

        emitter.onCompletion(() -> sseConnections.remove(userId));
        emitter.onTimeout(() -> sseConnections.remove(userId));
        emitter.onError(e -> sseConnections.remove(userId));
    }

    @Override
    public String getChannel() {
        return "INAPP";
    }
}