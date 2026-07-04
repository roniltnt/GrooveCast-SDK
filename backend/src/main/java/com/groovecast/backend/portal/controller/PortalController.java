package com.groovecast.backend.portal.controller;

import com.groovecast.backend.portal.dto.CrashLogResponse;
import com.groovecast.backend.portal.dto.DashboardOverviewResponse;
import com.groovecast.backend.portal.dto.HeatmapBucketResponse;
import com.groovecast.backend.portal.dto.RetentionCurveResponse;
import com.groovecast.backend.portal.dto.TrackStatsResponse;
import com.groovecast.backend.portal.service.ErrorAnalyticsService;
import com.groovecast.backend.portal.service.OverviewAnalyticsService;
import com.groovecast.backend.portal.service.TrackAnalyticsService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@Validated
@RestController
@RequestMapping("/api/v1/portal")
@RequiredArgsConstructor
public class PortalController {

    private final TrackAnalyticsService    trackAnalyticsService;
    private final OverviewAnalyticsService overviewAnalyticsService;
    private final ErrorAnalyticsService    errorAnalyticsService;

    @GetMapping("/tracks/{trackId}/retention")
    public ResponseEntity<RetentionCurveResponse> getRetentionCurve(
            @PathVariable @NotBlank String trackId,
            @RequestParam(value = "bucketSizeMs", defaultValue = "10000")
            @Min(value = 1_000,   message = "bucketSizeMs must be at least 1000 (1 second)")
            @Max(value = 300_000, message = "bucketSizeMs must be at most 300000 (5 minutes)")
            int bucketSizeMs
    ) {
        log.debug("Retention request — trackId={} bucketSizeMs={}", trackId, bucketSizeMs);
        return ResponseEntity.ok(trackAnalyticsService.getRetentionCurve(trackId, bucketSizeMs));
    }

    @GetMapping("/tracks/{trackId}/stats")
    public ResponseEntity<TrackStatsResponse> getTrackStats(
            @PathVariable @NotBlank String trackId
    ) {
        log.debug("Stats request — trackId={}", trackId);
        return ResponseEntity.ok(trackAnalyticsService.getTrackStats(trackId));
    }

    @GetMapping("/heatmap")
    public ResponseEntity<List<HeatmapBucketResponse>> getHeatmap(
            @RequestParam @NotBlank String trackId,
            @RequestParam(value = "bucketSizeMs", defaultValue = "10000")
            @Min(value = 1_000,   message = "bucketSizeMs must be at least 1000")
            @Max(value = 300_000, message = "bucketSizeMs must be at most 300000")
            int bucketSizeMs
    ) {
        log.debug("Heatmap request — trackId={} bucketSizeMs={}", trackId, bucketSizeMs);
        return ResponseEntity.ok(trackAnalyticsService.getHeatmapBuckets(trackId, bucketSizeMs));
    }

    @GetMapping("/dashboard/overview")
    public ResponseEntity<DashboardOverviewResponse> getDashboardOverview() {
        log.debug("Dashboard overview request");
        return ResponseEntity.ok(overviewAnalyticsService.getDashboardOverview());
    }

    @GetMapping("/errors/recent")
    public ResponseEntity<List<CrashLogResponse>> getRecentErrors(
            @RequestParam(value = "limit", defaultValue = "10")
            @Min(value = 1,   message = "limit must be at least 1")
            @Max(value = 100, message = "limit must be at most 100")
            int limit
    ) {
        log.debug("Recent errors request — limit={}", limit);
        return ResponseEntity.ok(errorAnalyticsService.getRecentErrors(limit));
    }
}
