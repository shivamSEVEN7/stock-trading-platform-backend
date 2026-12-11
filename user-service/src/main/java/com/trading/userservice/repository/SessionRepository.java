package com.trading.userservice.repository;

import com.trading.userservice.entity.Session;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface SessionRepository extends JpaRepository<Session, Long> {
    List<Session> findByUserUserIdAndActiveTrue(String userId);
    List<Session> findByUserUserIdAndActiveTrueAndExpiryAfter(String userId, Instant now);
    Session findBySessionId(String sessionId);
}
