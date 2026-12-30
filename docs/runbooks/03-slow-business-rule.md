# Runbook 03: Slow Business Rule Causing Integration Timeouts

> **Status:** Timeout and retry/pending-worker behavior verified locally with WireMock + PostgreSQL 18 (`ServiceNowRestClientFactoryTest`, `RetryingServiceNowClientTest`, `PendingAlertWorkerIntegrationTest`). Live ServiceNow PDI business rule reproduction pending PDI availability after the holidays.

## Symptom
Alert intake (`POST /api/alerts`) still replies `202 Accepted` quickly, but background processing slows down and `RestServiceNowClient` throws `ResourceAccessException` (read timeout). ServiceNow creates Incidents late or after the client has already timed out.

## How it's triggered
- **Local reproduction (WireMock):** Add a fixed delay to `POST /api/now/table/incident` exceeding the `readTimeout` passed to `ServiceNowRestClientFactory`.
- **On a ServiceNow PDI *(pending)*:** Add a synchronous *before insert* business rule on the `incident` table that sleeps for longer than the client read timeout (e.g. >10 s).

## How it was detected
- Client throws `ResourceAccessException` on `POST /api/now/table/incident` (bounded by `ServiceNowRestClientFactory` connect and read timeouts).
- Exhausted retries throw `ServiceNowUnavailableException("Timed out", e)`, leaving alerts in Postgres with status `PENDING`.
- On ServiceNow, `syslog_transaction` shows high `Business rule time` (or overall response time) on `/api/now/table/incident`.

## Diagnosis steps
1. Verify network/TLS latency vs. server processing time (compare `connectTimeout` failures vs. `readTimeout` failures).
2. In ServiceNow, open **System Logs → Transactions** (`syslog_transaction`), filter for `URL` containing `/api/now/table/incident`, and inspect total response time vs. **Business rule time** / **SQL time**.
3. Enable **Debug Business Rule** (`sys_script` diagnostics) for a single test `POST` to isolate which *before*/*after* synchronous rule is blocking the insert thread.
4. Check whether the PDI was simply waking up from hibernation (free developer instances sleep when idle; the first call after idle can be slow or fail).
5. Verify no duplicate Incidents were created while retries ran (see [Runbook 02](02-idempotency-timeout.md)).

## Root cause
Heavy or blocking work ran synchronously in a **before insert** business rule on `incident`, holding the Table API HTTP response open past the client's read timeout.

## Fix
- **ServiceNow side:** Move heavy work (notifications, external HTTP calls, multi-table rollups) out of synchronous *before* business rules into an **async** business rule, Flow Designer async flow, or scheduled job — keep *before* rules fast and local to the current record.
- **Service side (already implemented):**
  - `ServiceNowRestClientFactory` configures explicit `connectTimeout` and `readTimeout` on `JdkClientHttpRequestFactory` so one hung ServiceNow request cannot pin a thread forever.
  - `RetryingServiceNowClient` retries timeouts with backoff + jitter and checks `findByCorrelationId` first so a slow insert does not produce duplicates.
  - `PendingAlertWorker` keeps alerts in `PENDING` if ServiceNow remains slow across all attempts.

## Prevention
- Never call ServiceNow synchronously inside `POST /api/alerts` (intake saves first and returns `202 Accepted`).
- Always set explicit connect and read timeouts on HTTP clients (`ServiceNowRestClientFactory`).
- Pair timeouts with idempotent retries ([Runbook 02](02-idempotency-timeout.md)).
- On ServiceNow, review synchronous business rules on `incident` during code review — anything slow or external belongs in an async rule.
