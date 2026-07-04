package com.groovecast.backend.portal.dto;

public record TrackStatsResponse(
        String trackId,
        long   totalSessions,
        long   totalListenedMs,
        long   avgListenedMs,
        long   totalEventCount,
        long   completedSessions,
        double completionRate,
        long   computedAtMs
) {}
