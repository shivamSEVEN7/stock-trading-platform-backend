package com.tradely.notificationservice.service;

import com.tradely.notificationservice.dto.NotificationRequest;
import com.tradely.notificationservice.dto.PreferencesDTO;
import com.tradely.notificationservice.entity.Notification;
import com.tradely.notificationservice.entity.NotificationTemplate;
import com.tradely.notificationservice.entity.Recipient;
import com.tradely.notificationservice.entity.UserPreferences;
import com.tradely.notificationservice.enums.NotificationCategory;
import com.tradely.notificationservice.enums.NotificationChannel;
import com.tradely.notificationservice.enums.NotificationStatus;
import com.tradely.notificationservice.repository.NotificationRepository;
import com.tradely.notificationservice.repository.NotificationTemplateRepository;
import com.tradely.notificationservice.repository.RecipientRepository;
import com.tradely.notificationservice.repository.UserPreferencesRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationProcessor {

    private final RecipientRepository recipientRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final NotificationTemplateRepository templateRepository;
    private final NotificationRepository notificationRepository;
    private final InAppSender inAppSender;

    @Transactional
    public void processNotification(NotificationRequest request) {
        log.info("Processing notification: eventId={}, userId={}, type={}, category={}, priority={}",
                request.getEventId(), request.getUserId(), request.getType(),
                request.getCategory(), request.getPriority());

        // 1. Load recipient and preferences
        Recipient recipient = recipientRepository.findById(request.getUserId())
                .orElse(null);

        UserPreferences preferences = preferencesRepository.findById(request.getUserId())
                .orElseGet(() -> createDefaultPreferences(request.getUserId()));

        // 2. Resolve channels based on rules
        ChannelResolution resolution = resolveChannels(request, recipient, preferences);

        // 3. Insert notification rows (idempotent via unique constraint)
        for (NotificationChannel channel : resolution.getChannels()) {
            insertNotificationIfAbsent(request, channel, resolution.getStatus(channel));
        }

        // 4. Send for each PENDING channel
        for (NotificationChannel channel : resolution.getChannels()) {
            Notification notification = notificationRepository.findByEventIdAndChannel(
                    request.getEventId(), channel).orElse(null);

            if (notification != null && notification.getStatus() == NotificationStatus.PENDING) {
                sendNotification(notification, request, recipient, preferences);
            }
        }
    }

    private PreferencesDTO toDto(UserPreferences prefs) {
        return PreferencesDTO.builder()
                .emailEnabled(prefs.isEmailEnabled())
                .inappEnabled(prefs.isInappEnabled())
                .transactionalEnabled(prefs.isTransactionalEnabled())
                .alertsEnabled(prefs.isAlertsEnabled())
                .promotionalEnabled(prefs.isPromotionalEnabled())
                .doNotDisturb(prefs.isDoNotDisturb())
                .build();
    }

    private UserPreferences createDefaultPreferences(String userId) {
        UserPreferences prefs = UserPreferences.builder()
                .userId(userId)
                .emailEnabled(true)
                .inappEnabled(true)
                .transactionalEnabled(true)
                .alertsEnabled(true)
                .promotionalEnabled(false)
                .doNotDisturb(false)
                .build();
        return preferencesRepository.save(prefs);
    }

    private ChannelResolution resolveChannels(NotificationRequest request,
                                               Recipient recipient,
                                               UserPreferences preferences) {
        NotificationCategory category = request.getCategory();
        PreferencesDTO prefs = toDto(preferences);

        // SECURITY: always email + in-app (ignore toggles and DND)
        if (NotificationCategory.SECURITY == category) {
            return ChannelResolution.builder()
                    .addChannel(NotificationChannel.EMAIL, NotificationStatus.PENDING)
                    .addChannel(NotificationChannel.INAPP, NotificationStatus.PENDING)
                    .build();
        }

        // TRANSACTIONAL: in-app always; email if emailEnabled && transactionalEnabled
        if (NotificationCategory.TRANSACTIONAL == category) {
            ChannelResolution.Builder builder = ChannelResolution.builder()
                    .addChannel(NotificationChannel.INAPP, NotificationStatus.PENDING);
            if (prefs.isEmailEnabled() && prefs.isTransactionalEnabled()) {
                builder.addChannel(NotificationChannel.EMAIL, NotificationStatus.PENDING);
            } else {
                builder.addChannel(NotificationChannel.EMAIL, NotificationStatus.SKIPPED);
            }
            return builder.build();
        }

        // ALERT: channel toggle && alertsEnabled
        if (NotificationCategory.ALERT == category) {
            ChannelResolution.Builder builder = ChannelResolution.builder();
            if (prefs.isInappEnabled() && prefs.isAlertsEnabled()) {
                builder.addChannel(NotificationChannel.INAPP, NotificationStatus.PENDING);
            } else {
                builder.addChannel(NotificationChannel.INAPP, NotificationStatus.SKIPPED);
            }
            if (prefs.isEmailEnabled() && prefs.isAlertsEnabled()) {
                builder.addChannel(NotificationChannel.EMAIL, NotificationStatus.PENDING);
            } else {
                builder.addChannel(NotificationChannel.EMAIL, NotificationStatus.SKIPPED);
            }
            return builder.build();
        }

        // PROMOTIONAL: only if promotionalEnabled && channel toggle
        if (NotificationCategory.PROMOTIONAL == category) {
            ChannelResolution.Builder builder = ChannelResolution.builder();
            if (prefs.isPromotionalEnabled() && prefs.isInappEnabled()) {
                builder.addChannel(NotificationChannel.INAPP, NotificationStatus.PENDING);
            } else {
                builder.addChannel(NotificationChannel.INAPP, NotificationStatus.SKIPPED);
            }
            if (prefs.isPromotionalEnabled() && prefs.isEmailEnabled()) {
                builder.addChannel(NotificationChannel.EMAIL, NotificationStatus.PENDING);
            } else {
                builder.addChannel(NotificationChannel.EMAIL, NotificationStatus.SKIPPED);
            }
            return builder.build();
        }

        // Default: in-app only
        return ChannelResolution.builder()
                .addChannel(NotificationChannel.INAPP, NotificationStatus.PENDING)
                .addChannel(NotificationChannel.EMAIL, NotificationStatus.SKIPPED)
                .build();
    }

    private void insertNotificationIfAbsent(NotificationRequest request, NotificationChannel channel, NotificationStatus status) {
        try {
            Notification notification = Notification.builder()
                    .eventId(request.getEventId())
                    .userId(request.getUserId())
                    .type(request.getType())
                    .category(request.getCategory())
                    .channel(channel)
                    .priority(request.getPriority())
                    .status(status)
                    .build();

            // Render template
            renderTemplate(notification, request.getVariables());

            notificationRepository.save(notification);
        } catch (Exception e) {
            // Unique constraint violation = already exists, which is fine
            if (!e.getMessage().contains("uk_notification_event_channel")) {
                log.warn("Failed to insert notification for eventId={}, channel={}: {}",
                        request.getEventId(), channel, e.getMessage());
            }
        }
    }

    private void renderTemplate(Notification notification, Map<String, Object> variables) {
        Optional<NotificationTemplate> templateOpt = templateRepository.findById(
                new com.tradely.notificationservice.entity.NotificationTemplateId(
                        notification.getType(), notification.getChannel().name()));

        if (templateOpt.isPresent() && templateOpt.get().isActive()) {
            NotificationTemplate template = templateOpt.get();
            String subject = template.getSubject();
            String body = template.getBody();

            if (variables != null) {
                for (Map.Entry<String, Object> entry : variables.entrySet()) {
                    String placeholder = "{{" + entry.getKey() + "}}";
                    String value = entry.getValue() != null ? entry.getValue().toString() : "";
                    if (subject != null) subject = subject.replace(placeholder, value);
                    if (body != null) body = body.replace(placeholder, value);
                }
            }

            notification.setTitle(subject);
            notification.setBody(body);
        } else {
            // Fallback: use type as title, variables as body
            notification.setTitle(notification.getType());
            notification.setBody(variables != null ? variables.toString() : "");
        }
    }

    private void sendNotification(Notification notification,
                                   NotificationRequest request,
                                   Recipient recipient,
                                   UserPreferences preferences) {
        try {
            if (notification.getChannel() == NotificationChannel.EMAIL) {
                // DUMMY EMAIL - just log, don't actually send (mail disabled)
                if (recipient != null && recipient.getEmail() != null) {
                    log.info("=== DUMMY EMAIL ===");
                    log.info("To: {}", recipient.getEmail());
                    log.info("Subject: {}", notification.getTitle());
                    log.info("Body: {}", notification.getBody());
                    log.info("=== END DUMMY EMAIL ===");
                } else {
                    log.warn("No email address for recipient, skipping email for eventId: {}", notification.getEventId());
                }
            } else if (notification.getChannel() == NotificationChannel.INAPP) {
                inAppSender.send(notification);
            }

            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(Instant.now());

        } catch (Exception e) {
            log.error("Failed to send notification {} via {}: {}",
                    notification.getEventId(), notification.getChannel(), e.getMessage());
            notification.setStatus(NotificationStatus.RETRY);
            notification.setRetryCount(notification.getRetryCount() + 1);
            notification.setErrorMessage(e.getMessage());
            notification.setNextRetryAt(calculateNextRetry(notification.getRetryCount()));
        }
    }

    private Instant calculateNextRetry(int retryCount) {
        // Backoff: 1 min, 5 min, 15 min
        int minutes;
        switch (retryCount) {
            case 1: minutes = 1; break;
            case 2: minutes = 5; break;
            case 3: minutes = 15; break;
            default: minutes = 60; break;
        }
        return Instant.now().plusSeconds(minutes * 60L);
    }
}