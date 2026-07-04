package com.groovecast.backend.portal.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CrashLogEntry(
        String  sessionId,
        String  trackId,
        String  userId,
        String  errorMessage,
        long    positionMs,
        Instant recordedAt,
        Boolean isRecovery
) {}
