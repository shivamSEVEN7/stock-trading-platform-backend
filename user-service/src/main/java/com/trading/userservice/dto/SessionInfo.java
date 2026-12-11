package com.trading.userservice.dto;

import java.time.Instant;

public record SessionInfo(
        String id,
        String deviceType,
        String deviceInfo,
        String ipAddress,
        Instant loginTime,
        boolean currentSession
) {}