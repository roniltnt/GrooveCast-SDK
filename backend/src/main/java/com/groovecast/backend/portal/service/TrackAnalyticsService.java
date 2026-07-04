package com.groovecast.backend.portal.service;

import com.groovecast.backend.domain.ListeningSession;
import com.groovecast.backend.portal.dto.HeatmapBucket;
import com.groovecast.backend.portal.dto.HeatmapBucketResponse;
import com.groovecast.backend.portal.dto.RawDataPoint;
import com.groovecast.backend.portal.dto.RawStatsResult;
import com.groovecast.backend.portal.dto.RetentionCurveResponse;
import com.groovecast.backend.portal.dto.RetentionDataPointDto;
import com.groovecast.backend.portal.dto.TrackStatsResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.GroupOperation;
import org.springframework.data.mongodb.core.aggregation.MatchOperation;
import org.springframework.data.mongodb.core.aggregation.SortOperation;
import org.springframework.data.mongodb.core.aggregation.UnwindOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TrackAnalyticsService {

    // Prevents clients from requesting per-ms buckets that would produce
    // millions of pipeline documents for long tracks.
    static final int MIN_BUCKET_MS = 1_000;

    // A 3-hour track with 5-minute buckets still produces 36 usable data points.
    static final int MAX_BUCKET_MS = 300_000;

    private final MongoTemplate mongoTemplate;

    public RetentionCurveResponse getRetentionCurve(String trackId, int bucketSizeMs) {
        int effectiveBucket = Math.max(MIN_BUCKET_MS, Math.min(MAX_BUCKET_MS, bucketSizeMs));

        // Separate count query rather than computing totalSessions inside the aggregation:
        // avoids an extra $group-over-all-results stage that would scan every event.
        long totalSessions = mongoTemplate.count(
                Query.query(Criteria.where("trackId").is(trackId)),
                ListeningSession.class
        );

        if (totalSessions == 0) {
            log.debug("No sessions found for trackId={}", trackId);
            return new RetentionCurveResponse(trackId, bucketSizeMs, 0, 0L, List.of());
        }

        log.debug("Retention aggregation — trackId={} bucket={}ms totalSessions={}",
                trackId, effectiveBucket, totalSessions);

        List<RawDataPoint> rawPoints = runRetentionAggregation(trackId, effectiveBucket);

        if (rawPoints.isEmpty()) {
            return new RetentionCurveResponse(trackId, bucketSizeMs, 0, 0L, List.of());
        }

        List<RetentionDataPointDto> points = buildRetentionCurve(rawPoints, totalSessions);

        // Included so the frontend can normalise heatmap colour intensity
        // (colour = listenerCount / peakListenerCount) without a second pass.
        long peakListenerCount = points.stream()
                .mapToLong(RetentionDataPointDto::listenerCount)
                .max()
                .orElse(0L);

        return new RetentionCurveResponse(trackId, bucketSizeMs, points.size(), peakListenerCount, points);
    }

    public TrackStatsResponse getTrackStats(String trackId) {
        // Derives listen time from max(events.positionMs) per session rather than the
        // pre-computed totalListenedMs counter. The counter requires intervalMs in the
        // ingested payload; if the SDK omits that field the counter stays permanently 0.

        MatchOperation matchTrack    = Aggregation.match(Criteria.where("trackId").is(trackId));
        UnwindOperation unwindEvents = Aggregation.unwind("events");

        // Filter on positionMs rather than eventType: some SDK versions omit eventType.
        MatchOperation matchPosition = Aggregation.match(
                Criteria.where("events.positionMs").gt(0)
        );

        AggregationOperation groupBySession = ctx -> new Document("$group", new Document()
                .append("_id",           "$sessionId")
                .append("maxPositionMs", new Document("$max", "$events.positionMs"))
                .append("eventCount",    new Document("$sum", 1))
                .append("completed",     new Document("$first", "$completed"))
        );

        AggregationOperation groupAll = ctx -> new Document("$group", new Document()
                .append("_id",               null)
                .append("totalSessions",     new Document("$sum", 1))
                .append("totalListenedMs",   new Document("$sum", "$maxPositionMs"))
                .append("avgListenedMs",     new Document("$avg", "$maxPositionMs"))
                .append("totalEventCount",   new Document("$sum", "$eventCount"))
                .append("completedSessions", new Document("$sum",
                        new Document("$cond", List.of("$completed", 1, 0))
                ))
        );

        List<RawStatsResult> results = mongoTemplate
                .aggregate(
                        Aggregation.newAggregation(
                                matchTrack, unwindEvents, matchPosition,
                                groupBySession, groupAll),
                        ListeningSession.class,
                        RawStatsResult.class)
                .getMappedResults();

        if (results.isEmpty()) {
            log.debug("No position events for trackId={} — falling back to session count", trackId);
            long totalSessions = mongoTemplate.count(
                    Query.query(Criteria.where("trackId").is(trackId)),
                    ListeningSession.class
            );
            return new TrackStatsResponse(trackId, totalSessions, 0L, 0L, 0L, 0L, 0.0,
                    Instant.now().toEpochMilli());
        }

        RawStatsResult raw = results.getFirst();
        double completionRate = raw.totalSessions() > 0
                ? round2dp((double) raw.completedSessions() / raw.totalSessions() * 100.0)
                : 0.0;

        return new TrackStatsResponse(
                trackId,
                raw.totalSessions(),
                raw.totalListenedMs(),
                (long) raw.avgListenedMs(),
                raw.totalEventCount(),
                raw.completedSessions(),
                round2dp(completionRate),
                Instant.now().toEpochMilli()
        );
    }

    public List<HeatmapBucketResponse> getHeatmapBuckets(String trackId, int bucketSizeMs) {
        int effectiveBucket = Math.max(MIN_BUCKET_MS, Math.min(MAX_BUCKET_MS, bucketSizeMs));

        MatchOperation matchTrack    = Aggregation.match(Criteria.where("trackId").is(trackId));
        UnwindOperation unwindEvents = Aggregation.unwind("events");
        MatchOperation matchPosition = Aggregation.match(
                Criteria.where("events.positionMs").gt(0)
        );

        AggregationOperation projectBucket = ctx -> new Document("$project",
                new Document("sessionId", 1)
                        .append("positionBucket", new Document("$multiply", List.of(
                                new Document("$toLong",
                                        new Document("$floor",
                                                new Document("$divide",
                                                        List.of("$events.positionMs", (long) effectiveBucket)
                                                )
                                        )
                                ),
                                (long) effectiveBucket
                        )))
        );

        GroupOperation groupBySessionAndBucket = Aggregation.group(
                org.springframework.data.mongodb.core.aggregation.Fields
                        .fields("sessionId", "positionBucket")
        );

        AggregationOperation projectBucketTop = ctx -> new Document("$project",
                new Document("positionBucket", "$_id.positionBucket")
        );

        GroupOperation groupByBucket = Aggregation.group("positionBucket")
                .count().as("count");

        AggregationOperation projectFinal = ctx -> new Document("$project",
                new Document("_id", 0)
                        .append("positionMs", "$_id")
                        .append("count",      1)
        );

        SortOperation sortAsc = Aggregation.sort(Sort.by(Sort.Direction.ASC, "positionMs"));

        return mongoTemplate
                .aggregate(
                        Aggregation.newAggregation(
                                matchTrack, unwindEvents, matchPosition,
                                projectBucket, groupBySessionAndBucket,
                                projectBucketTop, groupByBucket,
                                projectFinal, sortAsc),
                        ListeningSession.class,
                        HeatmapBucket.class)
                .getMappedResults()
                .stream()
                .map(b -> new HeatmapBucketResponse(b.positionMs(), b.count()))
                .toList();
    }

    private List<RawDataPoint> runRetentionAggregation(String trackId, int bucketSizeMs) {
        MatchOperation matchTrack       = Aggregation.match(Criteria.where("trackId").is(trackId));
        UnwindOperation unwindEvents    = Aggregation.unwind("events");

        // Filter on positionMs rather than eventType: some SDK versions omit eventType.
        // Events at positionMs=0 are excluded — they are session-start signals, not listener positions.
        MatchOperation matchPositionEvents = Aggregation.match(
                Criteria.where("events.positionMs").gt(0)
        );

        // $toLong is required because $divide returns Double in BSON; floor alone does not
        // cast to Long, which would break subsequent integer-keyed grouping and sorting.
        // Raw Document used here because the Spring Data DSL for floor(divide) is unreadable.
        AggregationOperation projectBucket = ctx -> new Document("$project",
                new Document("sessionId", 1)
                        .append("positionBucket", new Document("$multiply", List.of(
                                new Document("$toLong",
                                        new Document("$floor",
                                                new Document("$divide",
                                                        List.of("$events.positionMs", (long) bucketSizeMs)
                                                )
                                        )
                                ),
                                (long) bucketSizeMs
                        )))
        );

        GroupOperation groupBySessionAndBucket = Aggregation.group(
                org.springframework.data.mongodb.core.aggregation.Fields
                        .fields("sessionId", "positionBucket")
        );

        // After grouping by compound _id, positionBucket is nested as _id.positionBucket.
        // Promote it to a top-level field so the next $group stage can reference it directly.
        AggregationOperation projectBucketTopLevel = ctx -> new Document("$project",
                new Document("positionBucket", "$_id.positionBucket")
        );

        GroupOperation groupByBucket = Aggregation.group("positionBucket")
                .count().as("listenerCount");

        AggregationOperation projectFinal = ctx -> new Document("$project",
                new Document("_id", 0)
                        .append("positionMs",    "$_id")
                        .append("listenerCount", 1)
        );

        // Sort ascending so buildRetentionCurve can compute drop-off with a simple forward pass.
        SortOperation sortAsc = Aggregation.sort(Sort.by(Sort.Direction.ASC, "positionMs"));

        Aggregation pipeline = Aggregation.newAggregation(
                matchTrack, unwindEvents, matchPositionEvents,
                projectBucket, groupBySessionAndBucket, projectBucketTopLevel,
                groupByBucket, projectFinal, sortAsc
        );

        List<RawDataPoint> points = mongoTemplate
                .aggregate(pipeline, ListeningSession.class, RawDataPoint.class)
                .getMappedResults();

        log.debug("Retention aggregation produced {} bucket(s) for trackId={}", points.size(), trackId);
        return points;
    }

    private List<RetentionDataPointDto> buildRetentionCurve(
            List<RawDataPoint> rawPoints,
            long               totalSessions
    ) {
        List<RetentionDataPointDto> curve = new ArrayList<>(rawPoints.size());
        double previousRate = -1.0; // sentinel: no previous bucket

        for (RawDataPoint point : rawPoints) {
            double retentionRate = round2dp((double) point.listenerCount() / totalSessions * 100.0);

            // Clamp drop-off to 0: seek-forward events can produce listener counts at later
            // positions that exceed earlier ones, making naive subtraction go negative.
            double dropOffRate = previousRate < 0.0
                    ? 0.0
                    : round2dp(Math.max(0.0, previousRate - retentionRate));

            curve.add(new RetentionDataPointDto(
                    point.positionMs(),
                    point.listenerCount(),
                    retentionRate,
                    dropOffRate
            ));

            previousRate = retentionRate;
        }

        return List.copyOf(curve);
    }

    private static double round2dp(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
