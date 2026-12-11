package com.tradely.notificationservice.service;

import com.tradely.notificationservice.entity.Notification;
import com.tradely.notificationservice.entity.UserPreferences;
import com.tradely.notificationservice.enums.NotificationChannel;
import com.tradely.notificationservice.enums.NotificationStatus;
import com.tradely.notificationservice.repository.NotificationRepository;
import com.tradely.notificationservice.repository.RecipientRepository;
import com.tradely.notificationservice.repository.UserPreferencesRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class SweeperService {

    private final NotificationRepository notificationRepository;
    private final RecipientRepository recipientRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final InAppSender inAppSender;

    // Run every 30 seconds
    @Scheduled(fixedDelay = 30000)
    @Transactional
    public void sweep() {
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(120); // 2 minutes for PENDING

        List<Notification> notifications = notificationRepository.findNotificationsForRetry(
                cutoff, now, NotificationStatus.PENDING, NotificationStatus.RETRY);

        if (notifications.isEmpty()) {
            return;
        }

        log.info("Sweeper found {} notifications to retry", notifications.size());

        for (Notification notification : notifications) {
            try {
                retryNotification(notification);
            } catch (Exception e) {
                log.error("Sweeper failed to retry notification {}: {}",
                        notification.getEventId(), e.getMessage());
            }
        }
    }

    private void retryNotification(Notification notification) {
        var recipientOpt = recipientRepository.findById(notification.getUserId());
        var prefsOpt = preferencesRepository.findById(notification.getUserId());

        var recipient = recipientOpt.orElse(null);
        var preferences = prefsOpt.orElseGet(() -> UserPreferences.builder()
                .userId(notification.getUserId())
                .emailEnabled(true)
                .inappEnabled(true)
                .transactionalEnabled(true)
                .alertsEnabled(true)
                .promotionalEnabled(false)
                .doNotDisturb(false)
                .build());

        notification.setStatus(NotificationStatus.PENDING);

        try {
            if (notification.getChannel() == NotificationChannel.EMAIL) {
                // DUMMY EMAIL - just log, don't actually send (mail disabled)
                if (recipient != null && recipient.getEmail() != null) {
                    log.info("=== DUMMY EMAIL (RETRY) ===");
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
            notification.setErrorMessage(null);

        } catch (Exception e) {
            int nextRetryCount = notification.getRetryCount() + 1;
            notification.setRetryCount(nextRetryCount);
            notification.setErrorMessage(e.getMessage());

            if (nextRetryCount >= 3) {
                notification.setStatus(NotificationStatus.FAILED);
                log.warn("Notification {} failed after {} retries", notification.getEventId(), nextRetryCount);
            } else {
                notification.setStatus(NotificationStatus.RETRY);
                notification.setNextRetryAt(calculateNextRetry(nextRetryCount));
            }
        }
    }

    private Instant calculateNextRetry(int retryCount) {
        int minutes;
        switch (retryCount) {
            case 1: minutes = 1; break;
            case 2: minutes = 5; break;
            case 3: minutes = 15; break;
            default: minutes = 60; break;
        }
        return Instant.now().plusSeconds(minutes * 60L);
    }

    private void markFailed(Notification notification, String error) {
        notification.setStatus(NotificationStatus.FAILED);
        notification.setErrorMessage(error);
    }
}