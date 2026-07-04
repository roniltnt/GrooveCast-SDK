package com.groovecast.backend.portal.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RawOverviewResult(
        long         totalSessions,
        long         totalCrashSessions,
        long         completedSessions,
        List<String> distinctTracks
) {}
