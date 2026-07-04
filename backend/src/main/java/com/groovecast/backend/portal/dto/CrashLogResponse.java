package com.groovecast.backend.portal.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CrashLogResponse(
        String  sessionId,
        String  trackId,
        String  userId,
        String  errorMessage,
        long    positionMs,
        String  recordedAt,
        // @JsonProperty prevents Jackson from applying the JavaBeans "is" convention,
        // which strips the prefix and would serialize this field as "recovery" not "isRecovery".
        @JsonProperty("isRecovery") boolean isRecovery
) {}
