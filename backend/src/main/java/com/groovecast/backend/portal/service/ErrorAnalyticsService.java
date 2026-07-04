package com.groovecast.backend.portal.service;

import com.groovecast.backend.domain.ListeningSession;
import com.groovecast.backend.portal.dto.CrashLogEntry;
import com.groovecast.backend.portal.dto.CrashLogResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.MatchOperation;
import org.springframework.data.mongodb.core.aggregation.SortOperation;
import org.springframework.data.mongodb.core.aggregation.UnwindOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ErrorAnalyticsService {

    private final MongoTemplate mongoTemplate;

    public List<CrashLogResponse> getRecentErrors(int limit) {
        // Accept eventType="ERROR" OR non-blank errorMessage: some SDK versions omit eventType.
        Criteria errorCriteria = new Criteria().orOperator(
                Criteria.where("events.eventType").is("ERROR"),
                Criteria.where("events.errorMessage").ne(null).ne("")
        );
        MatchOperation matchSessions  = Aggregation.match(errorCriteria);
        UnwindOperation unwindEvents  = Aggregation.unwind("events");
        MatchOperation matchErrorEvents = Aggregation.match(
                new Criteria().orOperator(
                        Criteria.where("events.eventType").is("ERROR"),
                        Criteria.where("events.errorMessage").ne(null).ne("")
                )
        );
        AggregationOperation projectOutput = ctx -> new Document("$project", new Document()
                .append("_id",          0)
                .append("sessionId",    1)
                .append("trackId",      1)
                .append("userId",       1)
                .append("errorMessage", "$events.errorMessage")
                .append("positionMs",   "$events.positionMs")
                .append("recordedAt",   "$events.recordedAt")
                .append("isRecovery",   "$crashRecovery")
        );
        SortOperation sortDesc = Aggregation.sort(Sort.by(Sort.Direction.DESC, "recordedAt"));

        return mongoTemplate
                .aggregate(
                        Aggregation.newAggregation(
                                matchSessions, unwindEvents, matchErrorEvents,
                                projectOutput, sortDesc, Aggregation.limit(limit)),
                        ListeningSession.class,
                        CrashLogEntry.class)
                .getMappedResults()
                .stream()
                .map(e -> new CrashLogResponse(
                        e.sessionId(),
                        e.trackId(),
                        e.userId(),
                        e.errorMessage(),
                        e.positionMs(),
                        e.recordedAt() != null ? e.recordedAt().toString() : null,
                        e.isRecovery()
                ))
                .toList();
    }
}
