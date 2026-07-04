# GrooveCast Developer Documentation

> **Version:** 1.0 — SDK (Kotlin / Android), Backend (Java 21 / Spring Boot 3.3), Portal (React 18 / Vite)

---

## Table of Contents

1. [Introduction & Architecture](#1-introduction--architecture)
2. [Getting Started](#2-getting-started)
3. [SDK Integration](#3-sdk-integration)
4. [Examples & Best Practices](#4-examples--best-practices)
5. [REST API Reference](#5-rest-api-reference)

---

## 1. Introduction & Architecture

GrooveCast is a three-layer system for capturing, storing, and visualising listener engagement data for Android audio applications.

### 1.1 Android SDK — Offline-First Architecture

The SDK is built around a principle: **analytics must never affect playback**. Every analytics operation is asynchronous, and the SDK's own failures are swallowed silently so an SDK bug can never crash the host app.

#### Event Buffering (BatchAggregator)

The `HeartbeatScheduler` fires a coroutine every `heartbeatIntervalMs` (default: 10 seconds) while a track is playing. Each tick samples the current `positionMs` from ExoPlayer and produces a `HeartbeatEvent`. Events are handed to `BatchAggregator`, which accumulates them in memory behind a `Mutex`.

When the in-memory queue reaches `batchSize` events (default: 6 events = 60 seconds of data), `BatchAggregator` performs a **lock-then-snapshot** drain:

```
1. Acquire Mutex
2. Copy pendingEvents → snapshot list
3. Clear pendingEvents
4. Release Mutex                   ← new add() calls are unblocked immediately
5. Build HeartbeatPayload from snapshot
6. Dispatch to NetworkBatchSender  ← I/O happens outside the lock
```

This snapshot pattern means network I/O latency (potentially hundreds of milliseconds) never blocks the sampling ticker, preserving position accuracy.

#### Offline Caching (Room / SQLite)

`NetworkBatchSender` is the network gateway. When a batch is ready to dispatch:

- **Online:** The payload is POSTed immediately to `POST /api/v1/ingest/batch`.
- **Offline / network error:** The payload is serialised and inserted into a Room `heartbeat_queue` table (`HeartbeatEntity`). The batch is not lost.

Room persists the queue to SQLite, so events survive both app backgrounding and process death. A `RetryInterceptor` on the OkHttp client also handles transient failures (up to 3 retries with exponential backoff) before falling back to Room persistence.

#### Background Sync (WorkManager)

`SyncScheduler` enqueues a periodic `OfflineSyncWorker` using `WorkManager`. The worker runs on the default `offlineSyncIntervalMinutes` (15 minutes) and will only execute when a network connection is available (enforced via `NetworkType.CONNECTED` constraint). On each run it reads all queued `HeartbeatEntity` rows from Room, POSTs them to the backend with `crashRecovery = true`, and deletes successfully delivered rows.

```
Device goes offline
    │
    ▼
HeartbeatEvent → BatchAggregator → NetworkBatchSender → Room INSERT (heartbeat_queue)
                                                               │
Device comes online (≤ 15 min later)                          │
    │                                                          │
    ▼                                                          ▼
WorkManager fires OfflineSyncWorker ──────────────► POST /api/v1/ingest/batch
                                                    (crashRecovery: true)
                                                    → Room DELETE on 2xx
```

#### Natural Completion Detection

When ExoPlayer fires `Player.STATE_ENDED`, `GrooveCastSDK` detects the terminal state via a `StateFlow.first { it is PlaybackState.Ended }` coroutine observer launched alongside each session. It calls `HeartbeatScheduler.stopAndFlush(completed = true)`, which stamps the final heartbeat event with `eventType = "END"` before flushing. This gives the backend a reliable completion signal without requiring any code in the host app.

#### SDK Lifecycle (4 Phases)

```
Phase 1 — Auto Init (zero host-app code)
  GrooveCastInitializer (androidx.startup) runs before Application.onCreate()
  → GrooveCastSDK singleton created, Application context stored

Phase 2 — Configure
  AudioMetrics.configure(GrooveCastConfig)
  → API key validated, WorkManager sync scheduled, crash reporter installed

Phase 3 — Operation
  AudioMetrics.play() / pause() / resume() / seekTo() / stop()
  → ExoPlayer managed, HeartbeatScheduler runs, batches flushed to backend

Phase 4 — Shutdown
  AudioMetrics.shutdown()
  → HeartbeatScheduler.stopAndFlush(), ExoPlayer.release(), sdkScope.cancel()
```

---

### 1.2 Backend Architecture

The Spring Boot backend is stateless and horizontally scalable. All state lives in MongoDB Atlas.

#### Ingest Path

```
POST /api/v1/ingest/batch
    │
    ▼
ApiKeyAuthFilter (OncePerRequestFilter, highest precedence)
    │  401 if x-api-key missing or invalid
    │  429 if Bucket4j token bucket empty (per-key, in-memory)
    ▼
IngestController
    │  @Valid @RequestBody — Bean Validation on HeartbeatBatchRequest
    ▼
IngestService.buildUpsertCommand()   ← pure function, no I/O
    │  maps DTOs → domain HeartbeatEvents
    │  detects completion via COMPLETION_EVENT_TYPES = {"STOP", "END"}
    ▼
IngestService.processBatch()
    │
    ▼
ListeningSessionRepository.upsertSession()
    │  Single atomic MongoDB upsert:
    │    $setOnInsert — seed metadata fields on first batch only
    │    $push/$each  — append events array (never overwrites)
    │    $inc         — increment totalEventCount
    │    $set         — update lastUpdatedAt, completed flag
    ▼
MongoDB listening_sessions collection
```

The `$push/$each` atomic append means concurrent batches from the same session (retry race) can never corrupt or lose events. `$setOnInsert` ensures metadata fields are written exactly once even when two threads race on the initial upsert.

#### Analytics Path (Portal)

```
GET /api/v1/portal/tracks/{trackId}/retention
GET /api/v1/portal/tracks/{trackId}/stats
GET /api/v1/portal/heatmap
GET /api/v1/portal/dashboard/overview
GET /api/v1/portal/errors/recent
    │
    ▼
PortalController (thin — routes and parameter validation only)
    │
    ├── TrackAnalyticsService   → getRetentionCurve() / getTrackStats() / getHeatmapBuckets()
    ├── OverviewAnalyticsService → getDashboardOverview()
    └── ErrorAnalyticsService   → getRecentErrors()
         │
         ▼
    MongoTemplate.aggregate(...)   ← all computation in MongoDB pipelines
         │
         ▼
    Typed result records in com.groovecast.backend.portal.dto
```

All computation for analytics happens inside MongoDB aggregation pipelines. No post-processing in Java; the service methods receive typed Java records directly from Spring Data's `MappingMongoConverter`.

#### Retention Curve: 9-Stage Aggregation Pipeline

```
Stage 1  $match       — filter documents by trackId
Stage 2  $unwind      — explode events array (one document per event)
Stage 3  $match       — keep events where positionMs > 0
Stage 4  $project     — compute positionBucket:
                        $toLong($floor($divide([positionMs, bucketSizeMs]))) * bucketSizeMs
                        ($divide returns Double in BSON; $toLong prevents broken grouping)
Stage 5  $group       — group by {sessionId, positionBucket}
                        (deduplicates: each session counted once per bucket)
Stage 6  $project     — promote _id.positionBucket to top-level field
Stage 7  $group       — group by positionBucket, count distinct sessions → listenerCount
Stage 8  $project     — rename _id → positionMs
Stage 9  $sort        — ascending by positionMs (enables forward-pass drop-off computation)
```

The two-stage group (stages 5 and 7) is the critical deduplication step. Without it, a session that emits 3 heartbeats inside the same 10-second bucket would inflate that bucket's listener count by 3×.

---

> **[Architecture Diagram Placeholder]**
> *Insert a high-level system diagram showing: Android Device → Spring Boot Backend → MongoDB → React Portal data flow, with the offline sync path highlighted.*

---

## 2. Getting Started

### 2.1 Prerequisites

| Tool | Minimum Version |
|---|---|
| JDK | 21 |
| Apache Maven | 3.9 |
| Node.js | 20 LTS |
| MongoDB | 7.0 (local) or MongoDB Atlas (cloud) |
| Docker | Any recent version (optional, for local MongoDB) |
| Android Studio | Hedgehog (2023.1) or later |

---

### 2.2 Running the Backend Locally

**1. Start MongoDB**

```bash
docker run -d -p 27017:27017 --name groovecast-mongo mongo:7
```

**2. Configure environment variables**

Create `backend/src/main/resources/application-local.properties`:

```properties
spring.data.mongodb.uri=mongodb://localhost:27017/groovecast
groovecast.api-keys=test-api-key-123
rate-limit.rpm=60
rate-limit.burst=20
```

**3. Run the backend**

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

The server starts on `http://localhost:8080`. Health check: `GET http://localhost:8080/actuator/health`.

**4. Create MongoDB indexes** (run once)

```javascript
// In mongosh or MongoDB Compass Shell
use groovecast

db.listening_sessions.createIndex({ sessionId: 1 }, { unique: true })
db.listening_sessions.createIndex({ trackId: 1 })
db.listening_sessions.createIndex({ startedAt: -1 })
db.listening_sessions.createIndex({ "events.recordedAt": -1 })
```

---

### 2.3 Running the React Portal Locally

```bash
cd developer-portal
npm install
```

Create `developer-portal/.env.local`:

```env
VITE_API_BASE_URL=http://localhost:8080
VITE_API_KEY=test-api-key-123
```

```bash
npm run dev
# Portal available at http://localhost:5173
```

---

## 3. SDK Integration

### 3.1 Installation

Add JitPack to your root `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

Add the dependency to your app module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.your-org:GrooveCast-SDK:1.0.0")
}
```

---

### 3.2 Initialization

The SDK auto-initialises its context via `androidx.startup`. You only need to supply credentials in Phase 2.

**Step 1: Store your API key securely**

In `local.properties` (never commit):
```properties
GROOVECAST_API_KEY=your-api-key-here
```

Expose it via `BuildConfig` in `build.gradle.kts`:
```kotlin
android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField(
            "String",
            "GROOVECAST_API_KEY",
            "\"${properties["GROOVECAST_API_KEY"]}\""
        )
    }
}
```

**Step 2: Configure the SDK in `Application.onCreate()`**

```kotlin
class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        val config = GrooveCastConfig.Builder(
                apiKey = BuildConfig.GROOVECAST_API_KEY,
                userId = "user-stable-id-from-your-auth-system"
            )
            .baseUrl("https://your-backend.example.com")
            .batchSize(6)                        // flush every 6 events (60 s default)
            .heartbeatIntervalMs(10_000L)         // sample position every 10 seconds
            .offlineSyncIntervalMinutes(15L)      // WorkManager retry cadence
            .enableLogging(BuildConfig.DEBUG)     // verbose Logcat in debug only
            .enableCrashReporting(true)
            .build()

        AudioMetrics.configure(config)
    }
}
```

> **Important:** `AudioMetrics.configure()` is idempotent — only the first call takes effect. Subsequent calls are no-ops. This makes it safe to call from multiple entry points without guard logic.

**All `GrooveCastConfig.Builder` parameters:**

| Parameter | Type | Default | Description |
|---|---|---|---|
| `apiKey` *(required)* | `String` | — | Your GrooveCast API key. Validated on every backend request. |
| `userId` *(required)* | `String` | — | Stable opaque listener identifier from your auth system. |
| `baseUrl` | `String` | `https://api.groovecast.io` | Backend base URL. Override for local/staging environments. |
| `batchSize` | `Int` | `6` | Events per batch flush. Range: `[1, 50]`. |
| `heartbeatIntervalMs` | `Long` | `10_000` | Sampling interval in milliseconds. Minimum: `1_000`. |
| `offlineSyncIntervalMinutes` | `Long` | `15` | Minimum minutes between WorkManager offline retry attempts. |
| `enableLogging` | `Boolean` | `false` | Writes verbose output to Logcat. Must be `false` in production. |
| `enableCrashReporting` | `Boolean` | `true` | Installs a crash handler on the audio thread. |

---

### 3.3 Lifecycle Tracking

#### Build a TrackInfo object

```kotlin
val track = TrackInfo.Builder(
        trackId  = "track-abc-123",          // globally unique track identifier
        title    = "Midnight Echoes",
        artist   = "Luna Keys",
        audioUrl = "https://cdn.example.com/audio/midnight-echoes.mp3"
    )
    .durationMs(213_000L)                    // pass 0 for unknown/live streams
    .genre("Electronic")
    .albumArtUrl("https://cdn.example.com/art/midnight-echoes.jpg")
    .metadata("playlist_id", "pl_weekend_vibes")  // arbitrary key-value pairs
    .build()
```

**`TrackInfo` validation rules** (enforced in the constructor):
- `trackId` must not be blank
- `title` must not be blank
- `artist` must not be blank
- `audioUrl` must not be blank and must start with `http://` or `https://`
- `durationMs` must be non-negative

#### `startPlayback(track)` — Begin a session

```kotlin
AudioMetrics.play(track)
// Internally:
//   1. Cancels any previous natural-completion observer
//   2. Generates a fresh UUID session ID
//   3. Calls ExoPlayerManager.play() → prepares and starts the media source
//   4. Starts HeartbeatScheduler
//   5. Launches playbackEndObserverJob to detect STATE_ENDED
```

State transitions: `any` → `PlaybackState.Loading` → `PlaybackState.Playing`

#### `pausePlayback()` — Suspend a session

```kotlin
AudioMetrics.pause()
// Suspends audio output and pauses the heartbeat ticker.
// The session ID is preserved — resume() continues the same analytics session.
// No network requests are made.
```

State transition: `Playing` → `Paused`

#### `resumePlayback()` — Continue a paused session

```kotlin
AudioMetrics.resume()
// Restores audio from the paused position.
// Resumes the heartbeat ticker using the existing session ID.
```

State transition: `Paused` → `Playing`

#### `seekTo(positionMs)` — Seek within a track

```kotlin
AudioMetrics.seekTo(45_000L)  // seek to 0:45
// Analytics continuity is maintained.
// The next heartbeat tick records the post-seek position, creating the
// correct retention-curve shape on the backend (a position jump signals a seek).
```

#### `stop()` — End a session

```kotlin
AudioMetrics.stop()
// Cancels the natural-completion observer.
// Calls HeartbeatScheduler.stopAndFlush() — buffered events are POSTed immediately
// or written to Room if the device is offline.
// Releases ExoPlayer resources.
```

State transition: `any` → `Idle`

#### `shutdown()` — Tear down the SDK

```kotlin
// Typically in Application.onTerminate() or on user logout
AudioMetrics.shutdown()
// Stops playback, flushes heartbeat data, releases ExoPlayer,
// cancels the SDK-wide CoroutineScope.
// The SDK cannot be reused after shutdown within the same process.
```

---

### 3.4 Observing Playback State

`AudioMetrics.playbackState` is a `StateFlow<PlaybackState>` backed by ExoPlayer's event stream. Collect it on the main thread.

**Jetpack Compose:**

```kotlin
@Composable
fun PlayerScreen() {
    val state by AudioMetrics.playbackState.collectAsState()

    when (state) {
        is PlaybackState.Idle    -> IdleUI()
        is PlaybackState.Loading -> LoadingSpinner()
        is PlaybackState.Playing -> ActivePlayer(
            track      = state.track,
            positionMs = state.positionMs
        )
        is PlaybackState.Paused  -> PausedPlayer(
            track      = state.track,
            positionMs = state.positionMs
        )
        is PlaybackState.Ended   -> TrackCompletedUI(track = state.track)
        is PlaybackState.Error   -> ErrorUI(message = state.message)
    }
}
```

**Traditional View (Fragment / Activity):**

```kotlin
lifecycleScope.launch {
    repeatOnLifecycle(Lifecycle.State.STARTED) {
        AudioMetrics.playbackState.collect { state ->
            updateSeekBar(state.positionMs)
            updatePlayPauseButton(state.isPlaying)
        }
    }
}
```

**PlaybackState sealed class members:**

| State | Properties | When emitted |
|---|---|---|
| `Idle` | — | Initial state; after `stop()` or `shutdown()` |
| `Loading` | `track` | Immediately after `play()` while ExoPlayer buffers |
| `Playing` | `track`, `positionMs`, `sessionId` | When audio frames are being rendered |
| `Paused` | `track`, `positionMs`, `sessionId` | After `pause()` |
| `Ended` | `track` | When ExoPlayer fires `STATE_ENDED` naturally |
| `Error` | `message`, `track?`, `cause?` | On non-recoverable ExoPlayer failure |

---

### 3.5 Background Sync & Manual Flush

The SDK manages offline sync automatically via WorkManager. In most cases no manual intervention is needed.

**Triggering a manual sync** (e.g. when the user explicitly returns to a connectivity-dependent screen):

```kotlin
// The SyncScheduler exposes the WorkManager job name if you need to
// check its status from a ViewModel:
val syncWorkInfo = WorkManager.getInstance(context)
    .getWorkInfosForUniqueWorkLiveData("groovecast_offline_sync")
    .observe(viewLifecycleOwner) { infos ->
        val isRunning = infos.any { it.state == WorkInfo.State.RUNNING }
    }
```

**Opting out of auto-initialisation** (GDPR / consent gate):

Remove the initializer from the host app's manifest and call it manually after consent:

```xml
<!-- In your app's AndroidManifest.xml -->
<provider
    android:name="androidx.startup.InitializationProvider"
    android:authorities="${applicationId}.androidx-startup"
    tools:node="merge">
    <meta-data
        android:name="com.groovecast.sdk.initializer.GrooveCastInitializer"
        tools:node="remove" />
</provider>
```

```kotlin
// After the user grants analytics consent:
AppInitializer.getInstance(context)
    .initializeComponent(GrooveCastInitializer::class.java)
```

---

> **[SDK Integration Demo Placeholder]**
> *Insert a screen recording or GIF showing: SDK initialisation → track playback start → seek → pause → resume → track completion, with Logcat output visible showing heartbeat events being queued and flushed.*

---

## 4. Examples & Best Practices

### 4.1 Integrating with ExoPlayer State Listeners

If your host app manages its own `ExoPlayer` instance alongside the SDK (for example, to display a custom seek bar), wire up `Player.Listener` to mirror state changes through `AudioMetrics`:

```kotlin
class PlayerManager(private val context: Context) {

    private val exoPlayer = ExoPlayer.Builder(context).build()

    init {
        exoPlayer.addListener(object : Player.Listener {

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    AudioMetrics.resume()
                } else if (exoPlayer.playbackState != Player.STATE_ENDED) {
                    AudioMetrics.pause()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_ENDED -> {
                        // SDK detects STATE_ENDED internally via its own ExoPlayer instance.
                        // If you are sharing one ExoPlayer, call stop() here instead.
                        AudioMetrics.stop()
                    }
                    Player.STATE_IDLE -> {
                        // Player was reset or encountered an error — stop the SDK session.
                        if (exoPlayer.playerError != null) {
                            AudioMetrics.stop()
                        }
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // When the queue transitions to a new track, start a new SDK session.
                mediaItem?.let { item ->
                    val track = TrackInfo.Builder(
                        trackId  = item.mediaId,
                        title    = item.mediaMetadata.title.toString(),
                        artist   = item.mediaMetadata.artist.toString(),
                        audioUrl = item.localConfiguration?.uri.toString()
                    ).build()
                    AudioMetrics.play(track)
                }
            }
        })
    }
}
```

> **Best practice:** The GrooveCast SDK manages its own internal ExoPlayer instance. For most apps, **do not create a second ExoPlayer** — use `AudioMetrics.play()` / `pause()` / `resume()` / `seekTo()` directly and consume `AudioMetrics.playbackState` for UI updates. Only integrate with an external ExoPlayer instance if your app already owns a media session that cannot be migrated to the SDK.

### 4.2 Handling User Logout

Always shut down the SDK when a user logs out to prevent analytics events from bleeding across user sessions:

```kotlin
class AuthViewModel : ViewModel() {
    fun logout() {
        viewModelScope.launch {
            AudioMetrics.shutdown()        // flushes pending events, clears session
            authRepository.signOut()
            _navigationEvent.emit(NavTarget.Login)
        }
    }
}
```

### 4.3 Production Configuration Checklist

- [ ] `enableLogging(false)` in all production build variants
- [ ] API key stored in `local.properties`, exposed via `BuildConfig` — never hardcoded in source
- [ ] `userId` is a stable, opaque identifier (a UUID or hashed ID) — never use PII directly
- [ ] `durationMs` provided for all tracks with known lengths — improves completion-rate accuracy
- [ ] `trackId` is globally unique and stable across sessions — it is the primary analytics key

---

## 5. REST API Reference

All requests require the `x-api-key` header. The backend validates the key in `ApiKeyAuthFilter` — the filter runs at the highest servlet precedence, before any controller or Spring Security filter, so unauthenticated requests are rejected before any database I/O occurs.

### Authentication

```http
x-api-key: your-api-key-here
```

**Error responses:**

| Status | Condition |
|---|---|
| `401 Unauthorized` | `x-api-key` header missing or value not in the configured key set |
| `429 Too Many Requests` | Per-key rate limit exceeded. Response includes `Retry-After` and `X-RateLimit-Remaining: 0` headers |

Rate limiting uses a Bucket4j token bucket per API key (in-process, no Redis required). Tokens refill continuously (`refillGreedy`) to prevent thundering herd after quiet periods.

---

### 5.1 Ingest API

#### `POST /api/v1/ingest/batch`

Ingests a batch of heartbeat events for a listening session. Idempotent — retrying the same `session_id` batch is safe; events are appended atomically, never duplicated.

**Headers:**

```http
Content-Type: application/json
x-api-key: your-api-key-here
x-groovecast-client: android-sdk/1.0.0   (optional — SDK version tag)
```

**Request body:**

```json
{
  "session_id":           "550e8400-e29b-41d4-a716-446655440000",
  "user_id":              "user-xyz-789",
  "track_id":             "track-abc-123",
  "track_title":          "Midnight Echoes",
  "track_artist":         "Luna Keys",
  "track_genre":          "Electronic",
  "audio_url":            "https://cdn.example.com/audio/midnight-echoes.mp3",
  "track_duration_ms":    213000,
  "session_started_at_ms": 1700000000000,
  "crash_recovery":       false,
  "events": [
    {
      "event_type":      "HEARTBEAT",
      "position_ms":     10000,
      "recorded_at_ms":  1700000010000,
      "sequence_number": 1,
      "interval_ms":     10000,
      "error_message":   null
    },
    {
      "event_type":      "HEARTBEAT",
      "position_ms":     20000,
      "recorded_at_ms":  1700000020000,
      "sequence_number": 2,
      "interval_ms":     10000,
      "error_message":   null
    },
    {
      "event_type":      "END",
      "position_ms":     213000,
      "recorded_at_ms":  1700000213000,
      "sequence_number": 22,
      "interval_ms":     10000,
      "error_message":   null
    }
  ]
}
```

**Request field reference:**

| Field | Type | Required | Description |
|---|---|---|---|
| `session_id` | `string` | ✅ | UUID v4 analytics session identifier. Unique per play() call. |
| `user_id` | `string` | ✅ | Opaque listener identifier from the host app. |
| `track_id` | `string` | ✅ | Globally unique track identifier. Primary key for analytics. |
| `track_title` | `string` | — | Human-readable track name. |
| `track_artist` | `string` | — | Artist or creator name. |
| `track_genre` | `string` | — | Genre label (e.g. `"Jazz"`, `"Podcast"`). |
| `audio_url` | `string` | — | Source URL of the audio stream. |
| `track_duration_ms` | `long` | — | Total track duration in milliseconds. |
| `session_started_at_ms` | `long` | — | Unix epoch ms when `play()` was called. Falls back to server time if omitted (old SDK versions). |
| `crash_recovery` | `boolean` | ✅ | `true` when this batch is a retry from the offline queue. |
| `events` | `array` | ✅ | One or more heartbeat events. Must not be empty. |

**Event field reference:**

| Field | Type | Description |
|---|---|---|
| `event_type` | `string` | `HEARTBEAT`, `PLAY`, `PAUSE`, `SEEK`, `STOP`, `END`, `ERROR`. The `END` type marks natural track completion and triggers `completed = true` in MongoDB. |
| `position_ms` | `long` | Playback cursor position in milliseconds when the event was recorded. |
| `recorded_at_ms` | `long` | Unix epoch milliseconds when the event was captured. |
| `sequence_number` | `int` | Monotonically increasing counter within a session batch. |
| `interval_ms` | `long` | Milliseconds elapsed since the previous event in this session. |
| `error_message` | `string?` | Non-null only for `ERROR` events. Human-readable description of the failure. |

**Response `200 OK`:**

```json
{
  "success":         true,
  "message":         "Batch processed successfully.",
  "processed_count": 3,
  "session_id":      "550e8400-e29b-41d4-a716-446655440000"
}
```

**Validation error `400 Bad Request`:**

```json
{
  "timestamp": "2024-01-15T10:30:00Z",
  "status":    400,
  "errors": [
    "sessionId must not be blank",
    "events must not be empty"
  ]
}
```

---

### 5.2 Portal API (Analytics)

All portal endpoints are read-only and do not require a request body.

---

#### `GET /api/v1/portal/dashboard/overview`

Returns platform-wide aggregate metrics across all tracks and sessions.

**Request:**

```http
GET /api/v1/portal/dashboard/overview
x-api-key: your-api-key-here
```

**Response `200 OK`:**

```json
{
  "totalSessions":     14823,
  "totalListenedMs":   2873541000,
  "avgListenedMs":     193870,
  "totalTracks":       312,
  "totalCrashSessions": 214,
  "crashRate":         1.44,
  "avgCompletionRate": 38.72,
  "sessionsLast24h":   847,
  "computedAtMs":      1700000000000
}
```

**Response field reference:**

| Field | Type | Description |
|---|---|---|
| `totalSessions` | `long` | Total number of listening sessions across all tracks. |
| `totalListenedMs` | `long` | Sum of `max(positionMs)` per session — total listen time proxy. |
| `avgListenedMs` | `long` | Average `max(positionMs)` per session in milliseconds. |
| `totalTracks` | `long` | Number of distinct track IDs with at least one session. |
| `totalCrashSessions` | `long` | Sessions where `crashRecovery` was `true`. |
| `crashRate` | `double` | `(totalCrashSessions / totalSessions) * 100`, two decimal places. |
| `avgCompletionRate` | `double` | `(completedSessions / totalSessions) * 100`, two decimal places. |
| `sessionsLast24h` | `long` | Sessions started in the last 24 hours (rolling window). |
| `computedAtMs` | `long` | Server timestamp when the aggregation ran. |

> **Note on listen-time calculation:** `totalListenedMs` uses `max(events.positionMs)` per session as a proxy rather than summing `interval_ms`. This is intentional: some SDK versions may omit `interval_ms`, which would leave a pre-computed counter at 0. The `max(positionMs)` approach is robust even for those sessions.

---

#### `GET /api/v1/portal/tracks/{trackId}/retention?bucketSizeMs={ms}`

Returns the listener retention curve for a specific track. Powers the Heatmap Analyzer in the portal.

**Query parameters:**

| Parameter | Type | Default | Constraints | Description |
|---|---|---|---|---|
| `bucketSizeMs` | `int` | `10000` | `[1000, 300000]` | Time-bucket width in milliseconds. Smaller = higher resolution, more data points. |

**Request:**

```http
GET /api/v1/portal/tracks/track-abc-123/retention?bucketSizeMs=10000
x-api-key: your-api-key-here
```

**Response `200 OK`:**

```json
{
  "trackId":           "track-abc-123",
  "bucketSizeMs":      10000,
  "totalBuckets":      21,
  "peakListenerCount": 847,
  "points": [
    { "positionMs": 0,     "listenerCount": 847, "retentionRate": 100.0, "dropOffRate": 0.0  },
    { "positionMs": 10000, "listenerCount": 812, "retentionRate": 95.87, "dropOffRate": 4.13 },
    { "positionMs": 20000, "listenerCount": 743, "retentionRate": 87.72, "dropOffRate": 8.15 },
    { "positionMs": 30000, "listenerCount": 689, "retentionRate": 81.35, "dropOffRate": 6.37 }
  ]
}
```

| Field | Description |
|---|---|
| `peakListenerCount` | Maximum `listenerCount` across all buckets. Used by the frontend to normalise heatmap colour intensity without a second pass. |
| `points[].positionMs` | Start of the bucket interval in milliseconds. |
| `points[].listenerCount` | Number of distinct sessions that produced at least one event inside this bucket. |
| `points[].retentionRate` | `(listenerCount / totalSessions) * 100`. Range: 0.0–100.0. |
| `points[].dropOffRate` | Percentage of sessions lost since the previous bucket. Zero for the first bucket. Clamped to ≥ 0 to handle seek-forward anomalies. |

---

#### `GET /api/v1/portal/tracks/{trackId}/stats`

Returns aggregate statistics for a single track.

**Request:**

```http
GET /api/v1/portal/tracks/track-abc-123/stats
x-api-key: your-api-key-here
```

**Response `200 OK`:**

```json
{
  "trackId":           "track-abc-123",
  "totalSessions":     1024,
  "totalListenedMs":   198451200,
  "avgListenedMs":     193800,
  "totalEventCount":   12354,
  "completedSessions": 396,
  "completionRate":    38.67,
  "computedAtMs":      1700000000000
}
```

---

#### `GET /api/v1/portal/heatmap?trackId={id}&bucketSizeMs={ms}`

Returns raw listener counts per time-bucket for a track. A simplified alternative to the retention endpoint when the portal only needs the heatmap bars without retention-rate computation.

**Query parameters:**

| Parameter | Type | Default | Constraints |
|---|---|---|---|
| `trackId` | `string` | — | Required. |
| `bucketSizeMs` | `int` | `10000` | `[1000, 300000]` |

**Response `200 OK`:**

```json
[
  { "positionMs": 0,     "count": 847 },
  { "positionMs": 10000, "count": 812 },
  { "positionMs": 20000, "count": 743 }
]
```

---

#### `GET /api/v1/portal/errors/recent?limit={n}`

Returns the most recent error and crash events across all sessions.

**Query parameters:**

| Parameter | Type | Default | Constraints |
|---|---|---|---|
| `limit` | `int` | `10` | `[1, 100]` |

**Request:**

```http
GET /api/v1/portal/errors/recent?limit=5
x-api-key: your-api-key-here
```

**Response `200 OK`:**

```json
[
  {
    "sessionId":    "550e8400-e29b-41d4-a716-446655440000",
    "trackId":      "track-abc-123",
    "userId":       "user-xyz-789",
    "errorMessage": "Source error: Unable to connect to https://cdn.example.com/audio/midnight-echoes.mp3",
    "positionMs":   47200,
    "recordedAt":   "2024-01-15T10:30:00Z",
    "isRecovery":   true
  }
]
```

| Field | Description |
|---|---|
| `sessionId` | The analytics session in which the error occurred. |
| `positionMs` | Playback position (ms) when the error was captured. |
| `recordedAt` | ISO-8601 UTC timestamp of the error event. |
| `isRecovery` | `true` if this session was already flagged as a crash-recovery session. |

> **Matching logic:** An event is classified as an error if its `eventType` is `"ERROR"` **or** its `errorMessage` is non-blank. This dual-criteria approach handles SDK versions that may omit `eventType` but still populate `errorMessage`.

---

*For deployment instructions, environment variable reference, and Docker/Koyeb setup, see [`docs/deployment.md`](docs/deployment.md).*
