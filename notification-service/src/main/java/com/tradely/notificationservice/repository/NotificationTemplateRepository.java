package com.tradely.notificationservice.repository;

import com.tradely.notificationservice.entity.NotificationTemplate;
import com.tradely.notificationservice.entity.NotificationTemplateId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, NotificationTemplateId> {
}