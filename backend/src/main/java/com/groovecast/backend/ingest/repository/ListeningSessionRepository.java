package com.groovecast.backend.ingest.repository;

import com.groovecast.backend.domain.HeartbeatEvent;
import com.groovecast.backend.domain.ListeningSession;
import com.mongodb.client.result.UpdateResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

/**
 * Data-access layer for {@link ListeningSession} documents.
 *
 * <h3>Why MongoTemplate instead of MongoRepository</h3>
 * <p>The ingest operation needs a single atomic
 * {@code findOneAndUpdate / upsert} call that:
 * <ol>
 *   <li>Creates the document if it does not yet exist ({@code $setOnInsert})</li>
 *   <li>Appends new events to the embedded array without fetching or rewriting
 *       the whole document ({@code $push / $each})</li>
 *   <li>Atomically increments the pre-computed counters ({@code $inc})</li>
 * </ol>
 * {@code MongoRepository} does not expose the {@code Update} builder
 * required for this pattern. {@link MongoTemplate} does, and maps the
 * Java domain objects through the configured {@code MappingMongoConverter}
 * so all type conversions (e.g. {@link Instant} → ISODate) happen
 * transparently.
 *
 * <h3>Idempotency</h3>
 * <p>The {@code unique} index on {@code sessionId} guarantees that concurrent
 * retries from the SDK's offline queue cannot create duplicate session
 * documents. A second upsert for the same {@code sessionId} simply appends
 * events to the existing array.
 *
 * <h3>Thread safety</h3>
 * <p>{@link MongoTemplate} is thread-safe and intended to be injected as a
 * singleton bean (the default Spring lifecycle). No additional synchronisation
 * is needed here.
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class ListeningSessionRepository {

    private final MongoTemplate mongoTemplate;

    // ── Upsert command (write model) ──────────────────────────────────────────

    /**
     * Immutable value object carrying everything the repository needs to
     * execute one upsert operation.
     *
     * <p>Separating the write model from the HTTP request DTO means the
     * repository does not depend on any web layer types, and the service
     * can construct the command from any source (HTTP, test data, etc.).
     *
     * @param sessionId              unique session identifier (upsert key)
     * @param userId                 owner; stored on creation, never updated
     * @param trackId                host-app track identifier; stored on creation
     * @param trackTitle             display name; stored on creation
     * @param trackArtist            display name; stored on creation
     * @param trackGenre             optional; stored on creation
     * @param audioUrl               streaming URL; stored for diagnostics
     * @param trackDurationMs        full track length; stored on creation
     * @param startedAt              device wall-clock time of play(); stored on creation
     * @param clientSdkVersion       value of x-groovecast-client header
     * @param events                 converted {@link HeartbeatEvent} objects to append
     * @param totalListenedMsIncrement  sum of intervalMs across events in this batch
     * @param setCrashRecovery       when true, sets crashRecovery=true on the document
     *                               (a one-way flag — never reverted to false)
     * @param setCompleted           when true, sets completed=true on the document
     *                               (triggered by a STOP or END event in the batch)
     */
    public record UpsertCommand(
            String             sessionId,
            String             userId,
            String             trackId,
            String             trackTitle,
            String             trackArtist,
            String             trackGenre,
            String             audioUrl,
            Long               trackDurationMs,
            Instant            startedAt,
            String             clientSdkVersion,
            List<HeartbeatEvent> events,
            long               totalListenedMsIncrement,
            boolean            setCrashRecovery,
            boolean            setCompleted
    ) {}

    // ── Core upsert ───────────────────────────────────────────────────────────

    /**
     * Executes a MongoDB upsert that:
     * <ul>
     *   <li>Creates the {@link ListeningSession} document on first delivery</li>
     *   <li>Appends {@link UpsertCommand#events()} to the embedded array via
     *       {@code $push / $each} on subsequent deliveries</li>
     *   <li>Atomically updates counters and timestamps on every call</li>
     * </ul>
     *
     * <p>The generated MongoDB operation is roughly:
     * <pre>{@code
     * db.listening_sessions.updateOne(
     *   { sessionId: "<uuid>" },
     *   {
     *     $setOnInsert: { sessionId, userId, trackId, trackTitle, ... startedAt },
     *     $push:        { events: { $each: [ { eventType, positionMs, ... }, ... ] } },
     *     $set:         { lastUpdatedAt: <now> },
     *     $inc:         { eventCount: N, totalListenedMs: M }
     *   },
     *   { upsert: true }
     * )
     * }</pre>
     *
     * @param cmd all data needed for the upsert; built by {@link
     *            com.groovecast.backend.ingest.service.IngestService#buildUpsertCommand}
     * @return the MongoDB {@link UpdateResult} (matched/upserted counts)
     */
    public UpdateResult upsertSession(UpsertCommand cmd) {
        // ── Query: find the session document by its business key ──────────────
        Query query = Query.query(Criteria.where("sessionId").is(cmd.sessionId()));

        // ── Update: build the atomic multi-operator update ────────────────────
        Update update = new Update();

        // $setOnInsert — applied only when MongoDB creates a new document.
        // On subsequent deliveries these fields are ignored, preserving the
        // original session metadata even if a retry sends different values.
        update.setOnInsert("sessionId",        cmd.sessionId());
        update.setOnInsert("userId",           cmd.userId());
        update.setOnInsert("trackId",          cmd.trackId());
        update.setOnInsert("trackTitle",       cmd.trackTitle());
        update.setOnInsert("trackArtist",      cmd.trackArtist());
        update.setOnInsert("trackGenre",       cmd.trackGenre());
        update.setOnInsert("audioUrl",         cmd.audioUrl());
        update.setOnInsert("trackDurationMs",  cmd.trackDurationMs());
        update.setOnInsert("startedAt",        cmd.startedAt());
        update.setOnInsert("clientSdkVersion", cmd.clientSdkVersion());

        // $push / $each — appends all incoming events to the embedded array in
        // a single network round-trip. MongoDB atomically extends the array;
        // the rest of the document is NOT fetched or rewritten.
        // MappingMongoConverter serialises each HeartbeatEvent to a BSON sub-document,
        // including Instant → ISODate conversion for the recordedAt field.
        update.push("events").each(cmd.events().toArray(new HeartbeatEvent[0]));

        // $set — always-updated fields (timestamp).
        update.set("lastUpdatedAt", Instant.now());

        // $inc — atomically increments counters.
        // On a new document, MongoDB treats a missing field as 0 before applying
        // $inc, so no $setOnInsert initialisation of these fields is needed.
        update.inc("eventCount",       cmd.events().size());
        update.inc("totalListenedMs",  cmd.totalListenedMsIncrement());

        // One-way flags: $set only when flipping true; never reset to false.
        // crashRecovery: true if any batch for this session came from the offline queue.
        if (cmd.setCrashRecovery()) {
            update.set("crashRecovery", true);
        }
        // completed: true when the batch contains a STOP or END event.
        if (cmd.setCompleted()) {
            update.set("completed", true);
        }

        // ── Execute the upsert ────────────────────────────────────────────────
        UpdateResult result = mongoTemplate.upsert(query, update, ListeningSession.class);

        if (log.isDebugEnabled()) {
            boolean wasInsert = result.getUpsertedId() != null;
            log.debug("Upsert complete — sessionId={} action={} events=+{} listenedMs=+{}",
                    cmd.sessionId(),
                    wasInsert ? "INSERT" : "UPDATE",
                    cmd.events().size(),
                    cmd.totalListenedMsIncrement());
        }

        return result;
    }
}
