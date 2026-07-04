package com.groovecast.backend.ingest.controller;

import com.groovecast.backend.ingest.dto.BatchResponse;
import com.groovecast.backend.ingest.dto.HeartbeatBatchRequest;
import com.groovecast.backend.ingest.repository.ListeningSessionRepository.UpsertCommand;
import com.groovecast.backend.ingest.service.IngestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/v1/ingest")
@RequiredArgsConstructor
public class IngestController {

    private final IngestService ingestService;

    @PostMapping("/batch")
    public ResponseEntity<BatchResponse> ingestBatch(
            @Valid @RequestBody HeartbeatBatchRequest request,
            @RequestHeader(value  = "x-groovecast-client",
                           defaultValue = "unknown") String clientSdkVersion
    ) {
        log.debug("Batch received — sessionId={} events={} crashRecovery={}",
                request.sessionId(), request.events().size(), request.crashRecovery());

        UpsertCommand command = ingestService.buildUpsertCommand(request, clientSdkVersion);
        int           count   = ingestService.processBatch(command);

        return ResponseEntity.ok(new BatchResponse(
                true,
                "Batch processed successfully.",
                count,
                request.sessionId()
        ));
    }
}
