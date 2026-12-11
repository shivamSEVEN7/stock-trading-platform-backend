package com.tradely.notificationservice.repository;

import com.tradely.notificationservice.entity.Notification;
import com.tradely.notificationservice.enums.NotificationChannel;
import com.tradely.notificationservice.enums.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, String> {

    // Inbox queries
    Page<Notification> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    Page<Notification> findByUserIdAndChannelOrderByCreatedAtDesc(String userId, NotificationChannel channel, Pageable pageable);

    long countByUserIdAndIsReadFalse(String userId);

    long countByUserIdAndChannelAndIsReadFalse(String userId, NotificationChannel channel);

    // Sweeper queries
    @Query("SELECT n FROM Notification n WHERE " +
           "(n.status = :pendingStatus AND n.createdAt < :cutoff) " +
           "OR (n.status = :retryStatus AND n.nextRetryAt <= :now) " +
           "ORDER BY n.createdAt ASC")
    List<Notification> findNotificationsForRetry(
            @Param("cutoff") Instant cutoff,
            @Param("now") Instant now,
            @Param("pendingStatus") NotificationStatus pendingStatus,
            @Param("retryStatus") NotificationStatus retryStatus);

    // Idempotency check
    Optional<Notification> findByEventIdAndChannel(String eventId, NotificationChannel channel);

    // Update read status
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.userId = :userId")
    void markAllAsRead(@Param("userId") String userId);

    @Query("UPDATE Notification n SET n.isRead = true WHERE n.id = :id AND n.userId = :userId")
    int markAsRead(@Param("id") String id, @Param("userId") String userId);
}