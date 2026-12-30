# Incident Platform

A Java 21 / Spring Boot 4.2 / PostgreSQL 18 service that ingests infrastructure alerts, deduplicates and groups related ones, routes them, and creates or updates ServiceNow Incidents via the Table API.

> **Status:** **M0–M8 code & docs complete (268 passing tests).** HTTP integration, failure handling, Problem/Knowledge flows, and all 4 broken scenarios are verified locally with WireMock and PostgreSQL 18. Live ServiceNow developer instance (PDI) verification and demo screenshots are pending PDI availability after the holidays.

## Pipeline & architecture

`alert → intake → dedupe → group → route → ServiceNow → problem → knowledge`

```mermaid
flowchart LR
    A["Alert JSON"] --> B["POST /api/alerts<br/>(202 Accepted)"]
    B --> DB[("PostgreSQL 18")]
    DB --> W["PendingAlertWorker"]
    W --> P["AlertProcessor<br/>(dedupe, group, route,<br/>problem, knowledge)"]
    P --> R["RetryingServiceNowClient<br/>(backoff, jitter,<br/>correlation_id check)"]
    R --> S["RestServiceNowClient<br/>(timeouts, ACL warn)"]
    S --> SN["ServiceNow Table API"]
```

For sequence diagrams of idempotent retry/timeout recovery and the PostgreSQL ER schema, see **[docs/architecture.md](docs/architecture.md)**.

| Stage | Status | Summary |
| --- | --- | --- |
| **Intake** (`intake/`, `alert/`) | Built & tested | `POST /api/alerts` persists alerts and returns `202 Accepted`; invalid payloads return `400` `application/problem+json` with field errors |
| **Dedupe** (`dedupe/`) | Built & tested | Pure-Java `DedupeService` (`CREATE_NEW` / `DUPLICATE` / `REOPEN`), `IncidentRecord` + `V2` partial unique index, `AlertProcessor` |
| **Routing** (`routing/`) | Built & tested | `ImpactUrgencyMapper`, `CriticalityLookup` (`ConfigCriticalityLookup`), `AssignmentResolver` (exact → `alertType` → default triage group) |
| **ServiceNow** (`servicenow/`) | Built & tested | `ServiceNowClient`, `FakeServiceNowClient`, `RestServiceNowClient` (`POST`, `GET`, `PATCH` incl. `setParent`) verified with WireMock |
| **Grouping** (`grouping/`) | Built & tested | `DependencyLookup`, `ConfigDependencyLookup`, `GroupingService`, plus parent-first `GROUPED` and child-first re-parenting (15-min window) in `AlertProcessor` |
| **Resilience** (M5) | Built & tested | Connect/read timeouts (`ServiceNowRestClientFactory`), `RetryPolicy` (`429`/`5xx`, `Retry-After`, jitter), `RetryingServiceNowClient` (`correlation_id` idempotency check before retry), `PendingAlertWorker`, and `snSysId == null` recovery guards |
| **Problem & Knowledge** (M6) | Built & tested | Open/link Problem at 3 Incidents / 7 days (`V3`, `ProblemService`, `ProblemRecord`), attach KB articles via `m2m_kb_task` (reusing lookup), or post `"No KB article exists for {alertType}."` work note |
| **Runbooks** (M7) | Built & tested | Four runbooks in [`docs/runbooks/`](docs/runbooks/) + silent ACL field-drop warning check in `RestServiceNowClient.createIncident` (warns and keeps the Incident) |

## Why this project

Pairs banking Java backend work with hands-on ServiceNow ITSM experience (Incident, Problem, Change, Knowledge). Focuses on the real edges of alert-to-ticket automation: stale state, concurrent duplicates, unconfigured hosts, silent API quirks, and retry safety.

## Key design decisions

- **Save-first async intake (`202 Accepted`):** Persist alerts in Postgres before calling ServiceNow so downstream outages never drop an alert.
- **ServiceNow as source of truth:** Read live `state` and `resolved_at` from ServiceNow instead of trusting cached local state.
- **Database-enforced concurrency guard:** A partial unique index (`uq_active_incident_per_fingerprint` on `fingerprint WHERE active = true`) lets closed Incidents repeat over time while blocking two concurrent active rows. A `correlation_id` is saved *before* calling ServiceNow `POST`.
- **Urgency only escalates; `priority` is never sent:** Lowering urgency is a human decision, and omitting `priority` leaves ServiceNow's impact × urgency matrix authoritative.
- **Pure-Java decision core behind interfaces:** `DedupeService`, `GroupingService`, `ImpactUrgencyMapper`, and `AssignmentResolver` have no Spring, DB, or HTTP calls. `CriticalityLookup`, `DependencyLookup`, and `ServiceNowClient` are interfaces so configs and WireMock swap cleanly for CMDB / live ServiceNow.
- **Unconfigured host fallback:** Defaults to `MEDIUM` (`impact = 2`) + warning, matching the Service Desk assignment fallback. Production upgrade path: `CmdbCriticalityLookup` using a Postgres cache-aside table, TTL, and short negative caching against `cmdb_ci`.
- **Out of scope — Change Management:** CAB approvals, risk assessment, and implementation windows are human governance, not alert automation.
- **Spring Boot 4.2 details:** Uses modular `spring-boot-starter-restclient` and Jackson 3 (`tools.jackson.*`). Tests use shaded `wiremock-standalone:3.13.3` (no Jackson 2/3 clash) with `http2PlainDisabled(true)` so Java's `HttpClient` stays on HTTP/1.1 against Jetty/WireMock.

## Quick start

**Prerequisites:** Java 21, Docker Desktop.

```bash
docker compose up -d   # PostgreSQL 18 on localhost:5432
./mvnw test            # Flyway runs V1–V3; no live ServiceNow instance needed
./mvnw spring-boot:run
```

### Sample request

```bash
curl -i -X POST http://localhost:8080/api/alerts \
  -H "Content-Type: application/json" \
  -d '{
    "host": "db-prod-01",
    "alertType": "DISK_FULL",
    "message": "Disk /var at 95%",
    "severity": "CRITICAL",
    "timestamp": "2026-12-28T18:00:00Z"
  }'
```

Returns `202 Accepted`: `{ "id": 1, "status": "RECEIVED" }`
Invalid severity returns `400 Bad Request` (`application/problem+json`) with `errors.severity` naming the bad value and allowed enum constants.

## Testing & coverage

**268 passing tests:** plain JUnit 5 unit tests, WireMock HTTP & failure-handling contract tests (verbs, paths, percent-encoded `sysparm_query`, string field types, no `priority`, `404`, UTC parsing, `parent_incident`, Problem/KB endpoints incl. `m2m_kb_task` and `work_notes`, silent ACL field-drop `WARN` logs via Logback `ListAppender`, `429` + `Retry-After`, `5xx`/timeout idempotency lookup, non-retryable `400`/`401`/`403`, read timeouts), and real PostgreSQL 18 integration tests (partial unique indexes on `incident_record` and `problem_record`, `UNIQUE(correlation_id)`, `fk_incident_problem_record`, grouping/re-parenting, `PENDING` retry worker, `snSysId == null` recovery, and end-to-end Problem recurrence + KB attachment/work-note flows).

| Class | Line % | Branch % |
| --- | --- | --- |
| `ApiExceptionHandler` | 100% (19/19) | 100% (12/12) |
| `DedupeService` | 100% (14/14) | 100% (11/11) |
| `Urgency` / `Impact` / `ImpactUrgencyMapper` | 100% | 100% |
| `ConfigCriticalityLookup` | 100% (9/9) | 100% (2/2) |
| `AssignmentResolver` | 100% (14/14) | 100% (4/4) |
| `FakeServiceNowClient` | 100% (65/65) | 100% (14/14) |
| `RestServiceNowClient` | 100% (117/117) | 100% (40/40) |
| `AlertProcessor` | 100% (132/132) | 100% (52/52) |
| `PendingAlertWorker` | 100% (17/17) | 100% (2/2) |
| `ConfigDependencyLookup` | 100% (14/14) | 100% (4/4) |
| `GroupingService` | 100% (8/8) | 100% (6/6) |
| `ProblemService` | 100% (6/6) | 100% (2/2) |
| `ProblemRecord` | 100% (18/18) | — |
| `IncidentRecord` | 100% (30/30) | — |
| `ConfigKnowledgeLookup` | 100% (4/4) | — |
| `RetryPolicy` | 100% (13/13) | 100% (14/14) |
| `ServiceNowRestClientFactory` | 100% (7/7) | 100% (4/4) |
| `ServiceNowUnavailableException` | 100% (2/2) | — |
| `RetryingServiceNowClient` | 98.6% (71/72) | 94.4% (17/18) |

## Project layout

Package-by-feature under `io.github.sashin123.incident` (no separate `persistence/` layer):

```text
src/main/java/io/github/sashin123/incident/
├── intake/      AlertController, AlertService, AlertRequest, AlertAccepted, ApiExceptionHandler
├── alert/       Alert, AlertRepository, Severity, AlertStatus, AlertOutcome
├── dedupe/      DedupeService, AlertProcessor, PendingAlertWorker, IncidentRecord, IncidentRecordRepository, ...
├── grouping/    DependencyLookup, ConfigDependencyLookup, GroupingService
├── routing/     CriticalityLookup, ConfigCriticalityLookup, ImpactUrgencyMapper, AssignmentResolver, ...
├── problem/     ProblemService, ProblemRecord, ProblemRecordRepository
├── knowledge/   KnowledgeLookup, ConfigKnowledgeLookup
└── servicenow/  ServiceNowClient, RestServiceNowClient, RetryingServiceNowClient, FakeServiceNowClient,
                 ServiceNowRestClientFactory, RetryPolicy, ServiceNowUnavailableException, DTOs

src/main/resources/db/migration/
├── V1__create_alert_table.sql
├── V2__create_incident_record_table.sql
└── V3__create_problem_record_table.sql

docs/
├── architecture.md
└── runbooks/
    ├── 01-rate-limiting.md
    ├── 02-idempotency-timeout.md
    ├── 03-slow-business-rule.md
    └── 04-silent-acl-field-drop.md
```

## Runbooks & post-holiday live PDI checks

- **Architecture:** [docs/architecture.md](docs/architecture.md)
- **Runbooks (`docs/runbooks/`):**
  - [01 — Rate limiting (`429`)](docs/runbooks/01-rate-limiting.md)
  - [02 — Idempotency on timeout](docs/runbooks/02-idempotency-timeout.md)
  - [03 — Slow business rule timeouts](docs/runbooks/03-slow-business-rule.md)
  - [04 — Silent field drop from a write ACL](docs/runbooks/04-silent-acl-field-drop.md)
- **Live PDI checklist (post-holidays):** `reopen_count`, child auto-resolve, `correlation_id` writability, `m2m_kb_task`, silent ACL field drop, `429` / `Retry-After`, plus demo screenshots.

## Credits

Core application logic written by Sashin Trout. AI coding agents were used for architecture discussion, code review, and test generation, with every test and edge case reviewed and verified locally.
