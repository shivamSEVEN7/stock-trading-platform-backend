package com.tradely.notificationservice.service;

import com.tradely.notificationservice.enums.NotificationChannel;
import com.tradely.notificationservice.enums.NotificationStatus;
import lombok.Getter;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

@Getter
public class ChannelResolution {

    private final Map<NotificationChannel, NotificationStatus> channelStatus;

    private ChannelResolution(Map<NotificationChannel, NotificationStatus> channelStatus) {
        this.channelStatus = channelStatus;
    }

    public Set<NotificationChannel> getChannels() {
        return channelStatus.keySet();
    }

    public NotificationStatus getStatus(NotificationChannel channel) {
        return channelStatus.getOrDefault(channel, NotificationStatus.SKIPPED);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private final Map<NotificationChannel, NotificationStatus> channelStatus = new EnumMap<>(NotificationChannel.class);

        public Builder addChannel(NotificationChannel channel, NotificationStatus status) {
            channelStatus.put(channel, status);
            return this;
        }

        public ChannelResolution build() {
            return new ChannelResolution(channelStatus);
        }
    }
}