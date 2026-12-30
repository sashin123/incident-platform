# Runbook 02: Duplicate Incidents on Timeout (Idempotency)

> **Status:** Verified locally with WireMock + PostgreSQL 18 (`RetryingServiceNowClientTest`, `AlertProcessorIntegrationTest`, `PendingAlertWorkerIntegrationTest`). Live ServiceNow PDI verification pending PDI availability after the holidays.

## Symptom
After a read timeout on `POST /api/now/table/incident`, a naive retry creates a **second** ServiceNow Incident for the same alert (same host, alert type, and message, two different `INC` numbers).

## How it's triggered
- **Local reproduction (WireMock):** Configure WireMock to delay `POST /api/now/table/incident` past the client read timeout (e.g. > `readTimeout` configured in `ServiceNowRestClientFactory`) while still recording the request server-side, then stub `GET /api/now/table/incident?sysparm_query=correlation_id=...` to return the Incident that was created.
- **On a ServiceNow PDI *(pending)*:** Combine with [Runbook 03](03-slow-business-rule.md) — a slow *before insert* business rule causes the client to time out *after* ServiceNow inserts the record.

## How it was detected
- Client catches `ResourceAccessException` (read timeout) on `POST /api/now/table/incident`.
- Without idempotency, two `INC` rows appear in ServiceNow for the same alert / fingerprint.
- With local-first persistence, a row in `incident_record` exists with a `correlation_id` and `sn_sys_id = NULL` until recovered.

## Diagnosis steps
1. Treat a timeout as **"outcome unknown"**, never as "request failed."
2. Check Postgres `incident_record` for a row with `sn_sys_id IS NULL` and note its `correlation_id`.
3. Query ServiceNow directly with `GET /api/now/table/incident?sysparm_query=correlation_id={id}&sysparm_fields=sys_id,number` to confirm whether the first `POST` actually landed.
4. Check `syslog_transaction` on ServiceNow for the original `POST` timestamp and duration vs. the client's `readTimeout`.
5. Note: Spring's `RestClient` percent-encodes `=` in `sysparm_query` (`correlation_id%3D...`); WireMock stubs must match with `urlPathEqualTo` + `withQueryParam`.

## Root cause
HTTP timeouts are ambiguous: the server may have finished inserting the row and only delayed sending the response (or the connection dropped in flight). A blind retry replays `POST /api/now/table/incident` and creates a duplicate ticket.

## Fix
- **Generate and flush `correlation_id` locally *before* calling ServiceNow `POST`** (`AlertProcessor` saves `IncidentRecord` with `saveAndFlush` first).
- **Check before retrying create:** In `RetryingServiceNowClient.createIncident`, a `ResourceAccessException` (timeout) or `5xx` flips `AtomicBoolean mayAlreadyExist = true`. On the next attempt, it calls `delegate.findByCorrelationId(request.correlationId())` *first*. If a record exists, it returns that `CreatedIncident` instead of posting again.
- **Cross-batch recovery:** If all retries fail and `PendingAlertWorker` picks the alert up later, `AlertProcessor` sees `active.getSnSysId() == null`, runs `findByCorrelationId`, backfills `sn_sys_id` and `sn_number`, and never calls `GET .../incident/null`.

## Prevention
- Partial unique index `uq_active_incident_per_fingerprint` (`WHERE active = true`) blocks two active local rows for the same fingerprint.
- `UNIQUE` constraint on `incident_record.correlation_id` guarantees a single correlation key per Incident attempt.
- Always pair non-idempotent HTTP `POST` retries with a client-generated idempotency key and a pre-retry lookup.
- Verify on the live PDI that `correlation_id` is writable by the integration user via the Table API (see design doc PDI checklist).
