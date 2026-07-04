package com.groovecast.backend.portal.service;

import com.groovecast.backend.domain.ListeningSession;
import com.groovecast.backend.portal.dto.DashboardOverviewResponse;
import com.groovecast.backend.portal.dto.RawListenResult;
import com.groovecast.backend.portal.dto.RawOverviewResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.MatchOperation;
import org.springframework.data.mongodb.core.aggregation.UnwindOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class OverviewAnalyticsService {

    private final MongoTemplate mongoTemplate;

    public DashboardOverviewResponse getDashboardOverview() {
        Instant since24h = Instant.now().minus(24, ChronoUnit.HOURS);

        AggregationOperation sessionGroupAll = ctx -> new Document("$group", new Document()
                .append("_id",                null)
                .append("totalSessions",      new Document("$sum", 1))
                .append("totalCrashSessions", new Document("$sum",
                        new Document("$cond", List.of("$crashRecovery", 1, 0))))
                .append("completedSessions",  new Document("$sum",
                        new Document("$cond", List.of("$completed", 1, 0))))
                .append("distinctTracks",     new Document("$addToSet", "$trackId"))
        );

        List<RawOverviewResult> sessionResults = mongoTemplate
                .aggregate(Aggregation.newAggregation(sessionGroupAll),
                        ListeningSession.class,
                        RawOverviewResult.class)
                .getMappedResults();

        long sessionsLast24h = mongoTemplate.count(
                Query.query(Criteria.where("startedAt").gte(since24h)),
                ListeningSession.class
        );

        if (sessionResults.isEmpty()) {
            return new DashboardOverviewResponse(0L, 0L, 0L, 0L, 0L, 0.0, 0.0, sessionsLast24h,
                    Instant.now().toEpochMilli());
        }

        RawOverviewResult sessionRaw = sessionResults.getFirst();

        // Use max(positionMs) per session as a proxy for listen time: works even when
        // the SDK omits intervalMs, which would leave the pre-computed counter at 0.
        UnwindOperation unwindEvents  = Aggregation.unwind("events");
        MatchOperation matchPosition  = Aggregation.match(
                Criteria.where("events.positionMs").gt(0)
        );
        AggregationOperation groupBySession = ctx -> new Document("$group", new Document()
                .append("_id",           "$sessionId")
                .append("maxPositionMs", new Document("$max", "$events.positionMs"))
        );
        AggregationOperation groupAllListen = ctx -> new Document("$group", new Document()
                .append("_id",             null)
                .append("totalListenedMs", new Document("$sum", "$maxPositionMs"))
                .append("avgListenedMs",   new Document("$avg", "$maxPositionMs"))
        );

        List<RawListenResult> listenResults = mongoTemplate
                .aggregate(
                        Aggregation.newAggregation(
                                unwindEvents, matchPosition, groupBySession, groupAllListen),
                        ListeningSession.class,
                        RawListenResult.class)
                .getMappedResults();

        long totalListenedMs = 0L;
        long avgListenedMs   = 0L;
        if (!listenResults.isEmpty()) {
            RawListenResult lr = listenResults.getFirst();
            totalListenedMs = lr.totalListenedMs();
            avgListenedMs   = (long) lr.avgListenedMs();
        }

        long   totalTracks       = sessionRaw.distinctTracks() != null
                ? (long) sessionRaw.distinctTracks().size()
                : 0L;
        double crashRate         = sessionRaw.totalSessions() > 0
                ? round2dp((double) sessionRaw.totalCrashSessions() / sessionRaw.totalSessions() * 100.0)
                : 0.0;
        double avgCompletionRate = sessionRaw.totalSessions() > 0
                ? round2dp((double) sessionRaw.completedSessions() / sessionRaw.totalSessions() * 100.0)
                : 0.0;

        return new DashboardOverviewResponse(
                sessionRaw.totalSessions(),
                totalListenedMs,
                avgListenedMs,
                totalTracks,
                sessionRaw.totalCrashSessions(),
                crashRate,
                avgCompletionRate,
                sessionsLast24h,
                Instant.now().toEpochMilli()
        );
    }

    private static double round2dp(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
