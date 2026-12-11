package com.trading.userservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {
    // Lifecycle events: USER_REGISTERED, USER_UPDATED, USER_DELETED
    public static final String USER_LIFECYCLE_TOPIC = "user.lifecycle";

    // Security events: USER_PASSWORD_CHANGED, USER_LOGGED_IN
    public static final String USER_SECURITY_TOPIC = "user.security";

    @Bean
    public NewTopic userLifecycleTopic() {
        return TopicBuilder.name(USER_LIFECYCLE_TOPIC).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic userSecurityTopic() {
        return TopicBuilder.name(USER_SECURITY_TOPIC).partitions(6).replicas(1).build();
    }
}