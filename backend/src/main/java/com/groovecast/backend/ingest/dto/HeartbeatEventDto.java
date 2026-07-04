package com.groovecast.backend.ingest.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record HeartbeatEventDto(
        String eventType,
        long positionMs,
        long recordedAtMs,
        int sequenceNumber,
        long intervalMs,
        String errorMessage
) {}
