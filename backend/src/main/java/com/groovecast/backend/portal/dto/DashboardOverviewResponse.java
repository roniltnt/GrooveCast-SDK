package com.groovecast.backend.portal.dto;

public record DashboardOverviewResponse(
        long   totalSessions,
        long   totalListenedMs,
        long   avgListenedMs,
        long   totalTracks,
        long   totalCrashSessions,
        double crashRate,
        double avgCompletionRate,
        long   sessionsLast24h,
        long   computedAtMs
) {}
