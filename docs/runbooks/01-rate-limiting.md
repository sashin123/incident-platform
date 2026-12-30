# Runbook 01: ServiceNow Rate Limiting (`429 Too Many Requests`)

> **Status:** Verified locally with WireMock (`RetryingServiceNowClientTest`, `RetryPolicyTest`). Live ServiceNow PDI Rate Limit Rule verification pending PDI availability after the holidays.

## Symptom
Alert processing stalls or slows sharply during an alert burst. ServiceNow returns HTTP `429 Too Many Requests` (optionally with a `Retry-After` header in seconds). If rate limiting persists past the retry budget, alerts remain in Postgres with status `PENDING` instead of being lost.

## How it's triggered
- **Local reproduction (WireMock):** Return `429` (with or without `Retry-After`) from WireMock on `POST /api/now/table/incident` or other Table API endpoints, then call through `RetryingServiceNowClient`.
- **On a ServiceNow PDI *(pending)*:** Create a Rate Limit Rule scoped to the integration user with a very low threshold, then send a burst of alerts (e.g. `burst.json`).

## How it was detected
- HTTP `429` responses surface from `RestClientResponseException`.
- Repeated `429`s exhausting `RetryPolicy` attempts throw `ServiceNowUnavailableException` (`"Failed with 429"`), which `PendingAlertWorker` catches and leaves the alert in `PENDING`.
- On the ServiceNow side, check transaction logs (`syslog_transaction`) and Rate Limit Rule configuration (`sys_rate_limit_rules`).

## Diagnosis steps
1. Confirm the HTTP status code is `429` (not `401`/`403` auth/ACL or `5xx` server errors).
2. Inspect response headers for `Retry-After` (delta-seconds integer) and note whether ServiceNow actually sends it on the target instance.
3. Check whether duplicate alerts are causing unnecessary API calls — duplicates should only call ServiceNow when escalating urgency, reopening, or re-parenting.
4. Confirm `RetryPolicy` is configured with bounded max attempts and jitter, so waiting threads do not all wake up and retry on the exact same millisecond (thundering herd).

## Root cause
Request volume against the ServiceNow Table API exceeded the instance's configured Rate Limit Rule for the integration user.

## Fix
- Wrap `RestServiceNowClient` with `RetryingServiceNowClient` using `RetryPolicy`:
  - `429` is treated as retryable (`isRetryableStatus(429) == true`).
  - Uses exponential backoff (`1L << (attempt - 1)` base seconds) plus jitter via `DoubleSupplier`.
  - Honors numeric `Retry-After` seconds when present (parsed in `RetryingServiceNowClient.parseRetry`).
  - Does **not** run a `findByCorrelationId` lookup before retrying `429` on `createIncident`, because a `429` means ServiceNow rejected the request before executing it.
- If all attempts fail, `PendingAlertWorker` leaves the alert `PENDING` and retries it on a later pass (oldest first, via `findByStatusInOrderByReceivedAtAsc`).

## Prevention
- Save every alert to Postgres *before* calling ServiceNow (`202 Accepted` async intake).
- Avoid sending redundant ServiceNow calls for duplicates (only call on urgency escalation, reopen, or re-parent).
- Keep connect/read timeouts, bounded retries, and jitter enabled via `RetryPolicy` and `RetryingServiceNowClient`.
- Cache/limit lookup chatter (e.g. if replacing `ConfigCriticalityLookup` with `CmdbCriticalityLookup`, include TTL + short negative caching for unknown hosts).
