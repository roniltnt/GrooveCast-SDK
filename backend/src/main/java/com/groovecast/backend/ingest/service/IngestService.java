package com.groovecast.backend.ingest.service;

import com.groovecast.backend.domain.HeartbeatEvent;
import com.groovecast.backend.ingest.dto.HeartbeatBatchRequest;
import com.groovecast.backend.ingest.dto.HeartbeatEventDto;
import com.groovecast.backend.ingest.repository.ListeningSessionRepository;
import com.groovecast.backend.ingest.repository.ListeningSessionRepository.UpsertCommand;
import com.mongodb.client.result.UpdateResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class IngestService {

    private static final Set<String> COMPLETION_EVENT_TYPES = Set.of("STOP", "END");

    private final ListeningSessionRepository repository;

    // Separating command construction from execution makes this class unit-testable
    // without a running MongoDB: tests can assert on the UpsertCommand directly.
    public UpsertCommand buildUpsertCommand(HeartbeatBatchRequest request, String clientSdkVersion) {

        List<HeartbeatEvent> events = mapEvents(request.events());

        long totalListenedMsIncrement = computeTotalListenedMs(request.events());

        boolean hasCompletionEvent = request.events().stream()
                .anyMatch(e -> e.eventType() != null
                        && COMPLETION_EVENT_TYPES.contains(e.eventType().toUpperCase()));

        Instant startedAt = request.sessionStartedAtMs() != null
                ? Instant.ofEpochMilli(request.sessionStartedAtMs())
                : Instant.now(); // fallback: old SDK versions may omit this field

        return new UpsertCommand(
                request.sessionId(),
                request.userId(),
                request.trackId(),
                request.trackTitle(),
                request.trackArtist(),
                request.trackGenre(),
                request.audioUrl(),
                request.trackDurationMs(),
                startedAt,
                clientSdkVersion,
                events,
                totalListenedMsIncrement,
                request.crashRecovery(),
                hasCompletionEvent
        );
    }

    public int processBatch(UpsertCommand command) {
        if (command.events().isEmpty()) {
            // Guard against a race condition where @NotEmpty passed validation
            // but the list was somehow mutated before reaching the service.
            log.warn("processBatch called with empty events list for session {}",
                    command.sessionId());
            return 0;
        }

        UpdateResult result = repository.upsertSession(command);

        if (!result.wasAcknowledged()) {
            log.error("MongoDB write was not acknowledged for session {}", command.sessionId());
        }

        log.info("Ingested batch — sessionId={} events={} listenedMs={} crashRecovery={} completed={}",
                command.sessionId(),
                command.events().size(),
                command.totalListenedMsIncrement(),
                command.setCrashRecovery(),
                command.setCompleted());

        return command.events().size();
    }

    private List<HeartbeatEvent> mapEvents(List<HeartbeatEventDto> dtos) {
        return dtos.stream()
                .map(this::toHeartbeatEvent)
                .toList();
    }

    private HeartbeatEvent toHeartbeatEvent(HeartbeatEventDto dto) {
        return HeartbeatEvent.builder()
                .eventType(dto.eventType())
                .positionMs(dto.positionMs())
                .recordedAt(Instant.ofEpochMilli(dto.recordedAtMs()))
                .sequenceNumber(dto.sequenceNumber())
                .intervalMs(dto.intervalMs())
                .errorMessage(dto.errorMessage())
                .build();
    }

    private long computeTotalListenedMs(List<HeartbeatEventDto> events) {
        return events.stream()
                .mapToLong(HeartbeatEventDto::intervalMs)
                .filter(ms -> ms >= 0) // guard against corrupt SDK data
                .sum();
    }
}
