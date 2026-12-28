package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.routing.Urgency;

public record DedupeDecision(DedupeAction action, Urgency newUrgency) {
}
