package com.tradely.notificationservice.controller;

import com.tradely.notificationservice.dto.NotificationResponse;
import com.tradely.notificationservice.dto.PreferencesDTO;
import com.tradely.notificationservice.event.SseNotificationEvent;
import com.tradely.notificationservice.entity.Notification;
import com.tradely.notificationservice.entity.UserPreferences;
import com.tradely.notificationservice.enums.NotificationChannel;
import com.tradely.notificationservice.repository.NotificationRepository;
import com.tradely.notificationservice.repository.UserPreferencesRepository;
import com.tradely.notificationservice.service.InAppSender;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@Slf4j
public class NotificationController {

    private final NotificationRepository notificationRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final InAppSender inAppSender;

    private String getCurrentUserId(Jwt jwt) {
        return jwt.getClaimAsString("userId");
    }

    // GET /api/notifications?page=&size= - inbox
    @GetMapping
    public ResponseEntity<Page<NotificationResponse>> getInbox(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        String userId = getCurrentUserId(jwt);
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<Notification> notifications = notificationRepository
                .findByUserIdAndChannelOrderByCreatedAtDesc(userId, NotificationChannel.INAPP, pageable);

        Page<NotificationResponse> response = notifications.map(this::toResponse);
        return ResponseEntity.ok(response);
    }

    // GET /api/notifications/unread-count
    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Long>> getUnreadCount(@AuthenticationPrincipal Jwt jwt) {
        String userId = getCurrentUserId(jwt);
        long count = notificationRepository.countByUserIdAndChannelAndIsReadFalse(userId, NotificationChannel.INAPP);
        return ResponseEntity.ok(Map.of("unreadCount", count));
    }

    // PATCH /api/notifications/{id}/read
    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markAsRead(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id) {

        String userId = getCurrentUserId(jwt);
        int updated = notificationRepository.markAsRead(id, userId);

        if (updated > 0) {
            return ResponseEntity.ok().build();
        }
        return ResponseEntity.notFound().build();
    }

    // PATCH /api/notifications/read-all
    @PatchMapping("/read-all")
    public ResponseEntity<Void> markAllAsRead(@AuthenticationPrincipal Jwt jwt) {
        String userId = getCurrentUserId(jwt);
        notificationRepository.markAllAsRead(userId);
        return ResponseEntity.ok().build();
    }

    // GET /api/notifications/stream - SSE
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal Jwt jwt) {
        String userId = getCurrentUserId(jwt);
        log.info("SSE connection opened for user: {}", userId);

        SseEmitter emitter = new SseEmitter(Duration.ofHours(1).toMillis());
        inAppSender.registerSseConnection(userId, emitter);

        // Send initial connection event
        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("userId", userId, "timestamp", java.time.Instant.now())));
        } catch (Exception e) {
            log.warn("Failed to send initial SSE event: {}", e.getMessage());
        }

        return emitter;
    }

    // GET /api/notifications/preferences
    @GetMapping("/preferences")
    public ResponseEntity<PreferencesDTO> getPreferences(@AuthenticationPrincipal Jwt jwt) {
        String userId = getCurrentUserId(jwt);
        UserPreferences prefs = preferencesRepository.findById(userId)
                .orElseGet(() -> UserPreferences.builder()
                        .userId(userId)
                        .emailEnabled(true)
                        .inappEnabled(true)
                        .transactionalEnabled(true)
                        .alertsEnabled(true)
                        .promotionalEnabled(false)
                        .doNotDisturb(false)
                        .build());

        return ResponseEntity.ok(toPreferencesDTO(prefs));
    }

    // PUT /api/notifications/preferences
    @PutMapping("/preferences")
    public ResponseEntity<PreferencesDTO> updatePreferences(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody PreferencesDTO dto) {

        String userId = getCurrentUserId(jwt);

        UserPreferences prefs = preferencesRepository.findById(userId)
                .orElseGet(() -> UserPreferences.builder().userId(userId).build());

        prefs.setEmailEnabled(dto.isEmailEnabled());
        prefs.setInappEnabled(dto.isInappEnabled());
        prefs.setTransactionalEnabled(dto.isTransactionalEnabled());
        prefs.setAlertsEnabled(dto.isAlertsEnabled());
        prefs.setPromotionalEnabled(dto.isPromotionalEnabled());
        prefs.setDoNotDisturb(dto.isDoNotDisturb());

        preferencesRepository.save(prefs);

        return ResponseEntity.ok(toPreferencesDTO(prefs));
    }

    private NotificationResponse toResponse(Notification n) {
        return NotificationResponse.builder()
                .id(n.getId())
                .eventId(n.getEventId())
                .type(n.getType())
                .category(n.getCategory())
                .channel(n.getChannel())
                .priority(n.getPriority())
                .title(n.getTitle())
                .body(n.getBody())
                .status(n.getStatus())
                .isRead(n.isRead())
                .createdAt(n.getCreatedAt())
                .sentAt(n.getSentAt())
                .build();
    }

    private PreferencesDTO toPreferencesDTO(UserPreferences p) {
        return PreferencesDTO.builder()
                .emailEnabled(p.isEmailEnabled())
                .inappEnabled(p.isInappEnabled())
                .transactionalEnabled(p.isTransactionalEnabled())
                .alertsEnabled(p.isAlertsEnabled())
                .promotionalEnabled(p.isPromotionalEnabled())
                .doNotDisturb(p.isDoNotDisturb())
                .build();
    }
}