# Runbook 04: Silent Field Drop from a ServiceNow Write ACL

> **Status:** Prevention warning check implemented in `RestServiceNowClient.createIncident` and verified locally with WireMock. Live ServiceNow PDI ACL reproduction and reference-field response format (`sys_id` vs. link object) pending PDI availability after the holidays.

## Symptom
`POST /api/now/table/incident` returns **HTTP `201 Created`** with a valid `sys_id` and `number` — everything looks successful to the HTTP client — **but** a field we explicitly sent (such as `assignment_group`, `impact`, or `urgency`) is blank or unchanged on the created Incident in ServiceNow.

No `403 Forbidden` is returned. Alerting appears healthy while tickets silently land unassigned or at the wrong priority.

## How it's triggered
- **Local reproduction (WireMock):** Stub `POST /api/now/table/incident` to return `201 Created` with `sys_id` and `number`, while returning `assignment_group` (or `impact` / `urgency`) as `""`, omitted (`null`), or a different value than the request body sent.
- **On a ServiceNow PDI *(pending)*:** Remove the integration user's field-level `write` ACL (`sys_security_acl`) on `incident.assignment_group` while leaving table-level `create` intact, then send an alert.

## How it was detected
- Previously: only discovered when an engineer noticed unassigned Incidents piling up or wrong priorities on the board, because HTTP status was `201`.
- Now: `RestServiceNowClient.createIncident` compares the sent `assignment_group`, `impact`, and `urgency` values against the response payload and logs:
  ```text
  ServiceNow incident <number> returned <field>=<actual> instead of <expected> (possible field-level write ACL)
  ```

## Diagnosis steps
1. Compare the exact JSON payload **sent** on `POST /api/now/table/incident` with the JSON `result` **returned** by ServiceNow.
2. Confirm the field wasn't overwritten by a Business Rule, Client Script, or Assignment Rule (check the Incident's activity stream / audit history).
3. In ServiceNow, impersonate the dedicated integration user (never `admin`) and enable **Debug Security Rules** (ACL debugger).
4. Check table-level `incident` `create` vs. field-level `incident.<field>` `write` ACLs in `sys_security_acl`. Remember: a table-level `create` ACL lets the row be inserted even when a single field's `write` ACL evaluates to `false` (red/denied).
5. Also note a live-API nuance: without `sysparm_display_value=true`, ServiceNow may return reference fields like `assignment_group` as either a `sys_id` string, `""`, or a link object — verify the exact format on the target instance before relying on string equality in production.

## Root cause
The integration user had permission to create `incident` rows, but lacked field-level `write` access to one specific column (`assignment_group`). ServiceNow's Table API enforces ACLs per field and silently ignores/drops non-writable fields instead of failing the entire `POST` with `403`.

## Fix
- **ServiceNow side:** Grant the integration user's dedicated role the minimal field-level `write` ACL needed for `incident.assignment_group` (and confirm `impact`, `urgency`, `correlation_id`, `problem_id`, and `parent_incident` as well). Never fix this by giving the integration user `admin`.
- **Service side (prevention — implemented Dec 30):** `RestServiceNowClient.createIncident` inspects the response via `warnIfFieldDropped(...)` for `assignment_group`, `impact`, and `urgency`.
  - **Design choice: warn and keep the Incident.** Do *not* throw an exception when a field is dropped — an Incident landing in Service Desk triage with a loud warning log is far safer than breaking alerting and losing an outage page during an ACL drift.

## Prevention
- Test against ServiceNow with a dedicated least-privilege integration user (matching production), never `admin`.
- Compare critical sent fields against the Table API response and emit structured warning logs (`log.warn`) so silent drops surface in monitoring/alerting immediately.
- Alert on `possible field-level write ACL` log lines (e.g. after a ServiceNow upgrade or ACL change) so platform admins catch regressions before queues back up.
- Document and verify field-level write permissions as part of the integration deployment checklist.
