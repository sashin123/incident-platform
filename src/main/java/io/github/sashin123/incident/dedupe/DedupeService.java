package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.routing.Urgency;

import java.time.Duration;
import java.time.Instant;

public class DedupeService {

    private final Duration reopenWindow;

    public DedupeService(Duration reopenWindow) {
        this.reopenWindow = reopenWindow;
    }

    public DedupeDecision decide(ExistingIncident existing, Urgency incomingUrgency, Instant now) {
        if (existing == null) {
            return new DedupeDecision(DedupeAction.CREATE_NEW, incomingUrgency);
        }
        return switch (existing.state()) {
            case OPEN -> new DedupeDecision(DedupeAction.DUPLICATE, raisedUrgencyOrNull(existing, incomingUrgency));
            case RESOLVED -> {
                if (existing.resolvedAt() != null && Duration.between(existing.resolvedAt(), now).compareTo(reopenWindow) < 0) {
                    yield new DedupeDecision(DedupeAction.REOPEN, raisedUrgencyOrNull(existing, incomingUrgency));
                } else {
                    yield new DedupeDecision(DedupeAction.CREATE_NEW, incomingUrgency);
                }
            }
            case CLOSED -> new DedupeDecision(DedupeAction.CREATE_NEW, incomingUrgency)
            ;
        };


    }

    private Urgency raisedUrgencyOrNull(ExistingIncident existing, Urgency incomingUrgency) {
        if(incomingUrgency.isHigherThan(existing.currentUrgency())){
            return incomingUrgency;
        }
        return null;
    }
}
