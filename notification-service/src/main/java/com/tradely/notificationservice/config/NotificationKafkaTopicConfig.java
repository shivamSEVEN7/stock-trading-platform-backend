package com.tradely.notificationservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class NotificationKafkaTopicConfig {

    public static final String NOTIFICATION_DLQ_TOPIC = "notification.dlq";

    @Bean
    public NewTopic notificationDlqTopic() {
        return TopicBuilder.name(NOTIFICATION_DLQ_TOPIC)
                .partitions(6)
                .replicas(1)
                .build();
    }
}