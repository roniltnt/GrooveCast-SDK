package com.groovecast.backend.ingest.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

// JSON field names must match the SDK's @SerializedName annotations in IngestResponse.kt exactly.
public record BatchResponse(
        boolean success,
        String  message,
        @JsonProperty("processed_count") int    processedCount,
        @JsonProperty("session_id")      String sessionId
) {}
