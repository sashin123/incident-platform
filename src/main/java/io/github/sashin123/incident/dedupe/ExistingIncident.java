package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.routing.Urgency;

import java.time.Instant;

public record ExistingIncident(IncidentState state, Instant resolvedAt, Urgency currentUrgency) {

}
