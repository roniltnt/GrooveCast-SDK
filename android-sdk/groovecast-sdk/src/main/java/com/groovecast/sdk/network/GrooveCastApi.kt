package com.groovecast.sdk.network

import com.groovecast.sdk.api.models.HeartbeatPayload
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

// Return type is Response<T> rather than T so callers have access to the HTTP
// status code and error body. NetworkBatchSender and OfflineSyncWorker inspect
// the code to decide whether to retry (5xx, 429) or discard (4xx, 2xx) each payload.
internal interface GrooveCastApi {

    /**
     * Delivers a batch of heartbeat events to the backend analytics pipeline.
     *
     * Expected responses:
     *   200 OK   → payload accepted and queued for processing
     *   401/403  → invalid or missing API key; do NOT retry
     *   429      → rate limited; back off and retry via offline queue
     *   5xx      → server error; persist to Room and retry via WorkManager
     */
    @POST("api/v1/ingest/batch")
    suspend fun ingestBatch(
        @Body payload: HeartbeatPayload
    ): Response<IngestResponse>
}
