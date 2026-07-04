package com.groovecast.backend.ingest.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

// The SDK serializes its Kotlin HeartbeatPayload with snake_case @SerializedName annotations.
// @JsonNaming maps incoming snake_case JSON keys to camelCase Java fields.
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record HeartbeatBatchRequest(

        @NotBlank(message = "sessionId must not be blank")
        String sessionId,

        @NotBlank(message = "userId must not be blank")
        String userId,

        @NotBlank(message = "trackId must not be blank")
        String trackId,

        String trackTitle,
        String trackArtist,
        String trackGenre,
        String audioUrl,
        Long trackDurationMs,
        Long sessionStartedAtMs,

        @NotEmpty(message = "events must not be empty")
        List<HeartbeatEventDto> events,

        boolean crashRecovery

) {}
