# GrooveCast SDK & Analytics Portal

> Real-time audio telemetry for Android, built for production.

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-brightgreen?style=flat-square)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Kotlin-1.9-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Backend](https://img.shields.io/badge/Spring%20Boot-3.3-6DB33F?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org)
[![Database](https://img.shields.io/badge/MongoDB-7.0-47A248?style=flat-square&logo=mongodb&logoColor=white)](https://www.mongodb.com)
[![Portal](https://img.shields.io/badge/React-18%20%2B%20Vite-61DAFB?style=flat-square&logo=react&logoColor=white)](https://react.dev)
[![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)

---

GrooveCast is an **offline-first audio analytics SDK** for Android paired with a **Spring Boot ingest backend** and **React analytics portal**. Drop the SDK into any audio app to capture listener engagement, retention curves, and crash events — without impacting playback performance. All data flows to a self-hosted backend where a developer portal surfaces per-track heatmaps, completion rates, and error logs in real time.

---

## Key Features

- **Offline-First Heartbeat Engine** — batches playback events locally (Room) and syncs via WorkManager when connectivity is restored; survives process death and network loss
- **Natural Completion Detection** — uses ExoPlayer's `STATE_ENDED` to stamp a final `END` event, giving the backend a reliable `completed` flag without host-app instrumentation
- **Crash Recovery Tracking** — captures error events and recovery state per session; surfaced as a crash rate metric and filterable error log in the portal
- **Retention Curve & Drop-off Heatmap** — 9-stage MongoDB aggregation pipeline deduplicates listeners per time-bucket and computes per-bucket drop-off rates; rendered as a dual-axis Recharts chart
- **Atomic Upsert Ingest** — `$setOnInsert` + `$push/$each` strategy makes every batch idempotent; concurrent retries from the same session never corrupt data
- **API Key Auth + Rate Limiting** — per-key Bucket4j token bucket (no Redis required); `401`/`429` are enforced before any database I/O

---

## Architecture

```
Android SDK (Kotlin + Media3)
  └─ HeartbeatScheduler ──► BatchAggregator ──► Room (offline) ──► WorkManager sync
                                                       │
                                          POST /api/v1/ingest/batch
                                          x-api-key: <key>
                                                       │
Spring Boot Backend (Java 21)
  └─ ApiKeyAuthFilter → RateLimiter → IngestService → MongoTemplate
                                                       │
                                              MongoDB Atlas
                                         (listening_sessions collection)
                                                       │
                                          GET /api/v1/portal/*
                                                       │
React Developer Portal (Vite + Tailwind)
  └─ Dashboard (overview, crash log) + Heatmap Analyzer (retention curve, drop-off)
```

---

## Quick Start

**Prerequisites:** JDK 21+, Maven 3.9+, Node 20+, Docker

```bash
git clone https://github.com/your-org/GrooveCast-SDK.git
cd GrooveCast-SDK
```

**1. Start MongoDB**
```bash
docker run -d -p 27017:27017 --name groovecast-mongo mongo:7
```

**2. Start the backend**
```bash
cd backend
mvn spring-boot:run
# Listening on http://localhost:8080  |  test key: test-api-key-123
```

**3. Start the portal**
```bash
cd developer-portal
npm install
cp .env.example .env.local   # set VITE_API_BASE_URL and VITE_API_KEY
npm run dev
# Portal on http://localhost:5173
```

**Smoke test**
```bash
curl -X POST http://localhost:8080/api/v1/ingest/batch \
  -H "Content-Type: application/json" \
  -H "x-api-key: test-api-key-123" \
  -d '{
    "session_id": "test-001", "user_id": "u-1", "track_id": "t-1",
    "track_title": "Test Track", "track_duration_ms": 210000,
    "session_started_at_ms": 1700000000000, "crash_recovery": false,
    "events": [{"event_type":"HEARTBEAT","position_ms":10000,
                "recorded_at_ms":1700000010000,"sequence_number":1,"interval_ms":10000}]
  }'
# → {"success":true,"processed_count":1,"session_id":"test-001"}
```

**Android integration** — add the dependency, then:
```kotlin
AudioMetrics.configure(
    GrooveCastConfig.Builder(apiKey = BuildConfig.GROOVECAST_API_KEY, userId = user.id)
        .baseUrl("https://your-backend.example.com")
        .build()
)
AudioMetrics.startPlayback(TrackInfo.Builder(trackId = "t-1", audioUrl = streamUrl).build())
```

---

## 📚 Deep Dive Documentation

Full API references, SDK integration guide, aggregation pipeline internals, deployment instructions, and configuration options are in the [`docs/`](docs/) directory.

| Document | Description |
|---|---|
| [`docs/sdk-integration.md`](docs/sdk-integration.md) | Android SDK lifecycle, configuration, and wire format |
| [`docs/api-reference.md`](docs/api-reference.md) | All backend endpoints with request/response schemas |
| [`docs/architecture.md`](docs/architecture.md) | Design decisions, MongoDB upsert strategy, aggregation pipeline |
| [`docs/deployment.md`](docs/deployment.md) | Backend on Koyeb, portal on Vercel/Netlify, environment variables |

---

*Built with [Media3 ExoPlayer](https://developer.android.com/media/media3), [Spring Boot](https://spring.io/projects/spring-boot), [MongoDB](https://www.mongodb.com), [React](https://react.dev), [Recharts](https://recharts.org), and [Tailwind CSS](https://tailwindcss.com).*
