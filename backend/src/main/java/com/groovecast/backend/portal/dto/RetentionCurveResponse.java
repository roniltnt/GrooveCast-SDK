package com.groovecast.backend.portal.dto;

import java.util.List;

public record RetentionCurveResponse(
        String                      trackId,
        int                         bucketSizeMs,
        int                         totalBuckets,
        long                        peakListenerCount,
        List<RetentionDataPointDto> points
) {}
