package io.github.sashin123.incident.servicenow;

import io.github.sashin123.incident.dedupe.IncidentState;

import java.time.Instant;

public record IncidentStatus(IncidentState state, Instant resolvedAt) {
}
