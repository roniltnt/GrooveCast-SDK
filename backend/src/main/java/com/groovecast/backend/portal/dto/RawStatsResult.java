package com.groovecast.backend.portal.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RawStatsResult(
        long   totalSessions,
        long   totalListenedMs,
        double avgListenedMs,
        long   totalEventCount,
        long   completedSessions
) {}
