# Architecture — Incident Platform

This document explains how alerts move through `incident-platform`, how Postgres enforces concurrency and recovery invariants, and how retries stay idempotent when ServiceNow is slow or unavailable.

## 1. End-to-End Pipeline

```mermaid
flowchart LR
    A["Monitoring Alert<br/>(JSON webhook)"] --> B["AlertController<br/>POST /api/alerts"]
    B -->|"Validate & save<br/>status = RECEIVED"| DB[("PostgreSQL 18<br/>alert")]
    B -->|"202 Accepted<br/>(id, status)"| A

    DB --> W["PendingAlertWorker<br/>(RECEIVED / PENDING,<br/>oldest first)"]
    W --> P["AlertProcessor"]

    P --> D["DedupeService<br/>(pure Java)"]
    P --> G["GroupingService &<br/>DependencyLookup"]
    P --> R["ImpactUrgencyMapper,<br/>CriticalityLookup &<br/>AssignmentResolver"]
    P --> PR["ProblemService<br/>(3 in 7 days)"]
    P --> K["KnowledgeLookup<br/>(alertType to KB#)"]

    P --> RC["RetryingServiceNowClient<br/>(backoff + jitter,<br/>Retry-After, idempotency)"]
    RC --> SN["RestServiceNowClient<br/>(timeouts + ACL drop warn)"]
    SN --> API["ServiceNow Table API<br/>(incident, problem,<br/>kb_knowledge, m2m_kb_task)"]

    P --> REC[("PostgreSQL 18<br/>incident_record &<br/>problem_record")]
```

### Layer responsibilities

| Layer | Responsibility | Dependencies |
| --- | --- | --- |
| `intake/` | HTTP boundary (`POST /api/alerts`), bean validation, `400` `application/problem+json` error mapping | `alert/` |
| `alert/` | `Alert` entity, enums (`Severity`, `AlertStatus`, `AlertOutcome`), `AlertRepository` | JPA / Postgres |
| `dedupe/` | Pure-Java `DedupeService`, `IncidentRecord` (partial unique index), `AlertProcessor`, `PendingAlertWorker` | `alert/`, `grouping/`, `routing/`, `problem/`, `knowledge/`, `servicenow/` |
| `grouping/` | Parent lookup (`findOpenParent` → `GROUPED`) and child re-parenting within 15 min | Pure Java |
| `routing/` | `impact` from host criticality (default `2` + warn), `urgency` from severity, assignment lookup order (exact → `alertType` → triage default) | Pure Java |
| `problem/` | Recurrence rule (`3` Incidents in `7` days), `ProblemRecord` (partial unique index) | Pure Java + JPA |
| `knowledge/` | `alertType → KB number` lookup (`ConfigKnowledgeLookup`), attached via `m2m_kb_task` | Pure Java |
| `servicenow/` | `ServiceNowClient` port, `RestServiceNowClient` (HTTP + ACL drop warning), `RetryingServiceNowClient` decorator, `RetryPolicy`, `FakeServiceNowClient` | Spring `RestClient` |

**Design principle:** All decision logic (`DedupeService`, `GroupingService`, `ImpactUrgencyMapper`, `AssignmentResolver`, `ProblemService`, `RetryPolicy`) is plain Java with no Spring, JPA, or HTTP calls inside. External lookups and ServiceNow sit behind interfaces so unit tests stay fast and implementations can swap (e.g. `ConfigCriticalityLookup` → `CmdbCriticalityLookup`, `FakeServiceNowClient` → `RestServiceNowClient`).

---

## 2. Idempotent Retry & Timeout Recovery Flow

A timeout on `POST /api/now/table/incident` does **not** mean the request failed — it means the outcome is unknown. `incident-platform` protects against duplicate Incidents both within a retry loop and across worker runs:

```mermaid
sequenceDiagram
    participant AP as AlertProcessor
    participant DB as Postgres
    participant RC as RetryingServiceNowClient
    participant SN as ServiceNow Table API

    AP->>DB: saveAndFlush(IncidentRecord with correlation_id, sn_sys_id = NULL)
    AP->>RC: createIncident(request with correlation_id)
    RC->>SN: POST /api/now/table/incident
    Note over SN: Row inserted, response hangs past readTimeout
    SN-->>RC: ResourceAccessException (timeout)
    RC->>RC: mayAlreadyExist = true, backoff + jitter
    RC->>SN: GET /api/now/table/incident?sysparm_query=correlation_id=...
    alt Already created
        SN-->>RC: 200 [sys_id, number]
        RC-->>AP: CreatedIncident (no second POST)
    else Not found yet
        SN-->>RC: 200 []
        RC->>SN: POST /api/now/table/incident (retry)
    end
    Note over RC,AP: If all retries fail, Alert stays PENDING with sn_sys_id = NULL
    AP->>SN: On next worker pass, sees sn_sys_id == null, calls findByCorrelationId first
```

- **`429 Too Many Requests`:** retried with exponential backoff + jitter (honoring numeric `Retry-After`) **without** a correlation lookup, because ServiceNow rejected the call before executing it.
- **`5xx` / timeout:** flips `mayAlreadyExist = true`, so the next attempt queries `findByCorrelationId` first.
- **`400` / `401` / `403`:** never retried (permanent request or permission error).
- **Silent write ACL drop (`201` with dropped field):** `RestServiceNowClient.createIncident` warns via `log.warn` comparing sent vs. returned `assignment_group`, `impact`, and `urgency`, and **keeps the Incident** so alerting never breaks.

---

## 3. Data Model & Database Invariants

```mermaid
erDiagram
    ALERT {
        bigint id PK
        varchar fingerprint
        varchar host
        varchar alert_type
        text message
        varchar severity
        timestamptz fired_at
        timestamptz received_at
        varchar status
        varchar outcome
        bigint incident_record_id FK
    }

    INCIDENT_RECORD {
        bigint id PK
        varchar fingerprint
        varchar sn_sys_id
        varchar sn_number
        varchar correlation_id UK
        varchar current_urgency
        bigint parent_incident_record_id FK
        bigint problem_record_id FK
        boolean active
        timestamptz created_at
    }

    PROBLEM_RECORD {
        bigint id PK
        varchar fingerprint
        varchar sn_sys_id
        varchar sn_number
        boolean active
        timestamptz created_at
    }

    INCIDENT_RECORD ||--o{ ALERT : "tracks"
    INCIDENT_RECORD ||--o{ INCIDENT_RECORD : "parent_incident"
    PROBLEM_RECORD ||--o{ INCIDENT_RECORD : "links recurring"
```

### Enforced by PostgreSQL (Flyway `V1`–`V3`)
- **`uq_active_incident_per_fingerprint`** (`UNIQUE` on `incident_record(fingerprint) WHERE active = true`): allows historical closed Incidents to repeat while preventing two concurrent active rows for the same fingerprint.
- **`correlation_id UNIQUE`** on `incident_record`: guarantees one correlation key per Incident creation attempt.
- **`uq_active_problem_per_fingerprint`** (`UNIQUE` on `problem_record(fingerprint) WHERE active = true`): prevents opening two simultaneous Problems for the same recurring issue.
- Foreign keys: `fk_alert_incident_record`, self-referencing `parent_incident_record_id`, and `fk_incident_problem_record`.

---

## 4. Operational Runbooks

See [`docs/runbooks/`](runbooks/) for the four failure scenarios:
1. [01 — Rate limiting (`429`)](runbooks/01-rate-limiting.md)
2. [02 — Idempotency on timeout](runbooks/02-idempotency-timeout.md)
3. [03 — Slow business rule timeouts](runbooks/03-slow-business-rule.md)
4. [04 — Silent field drop from a write ACL](runbooks/04-silent-acl-field-drop.md)
