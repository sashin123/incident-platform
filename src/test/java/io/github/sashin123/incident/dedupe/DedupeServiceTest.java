package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.routing.Urgency;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DedupeServiceTest {

    private static final Duration REOPEN_WINDOW = Duration.ofHours(1);
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

    private final DedupeService dedupeService = new DedupeService(REOPEN_WINDOW);

    @Test
    void decideWhenExistingIsNullReturnsCreateNewWithIncomingUrgency() {
        // given
        Urgency incomingUrgency = Urgency.MEDIUM;

        // when
        DedupeDecision actual = dedupeService.decide(null, incomingUrgency, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.CREATE_NEW, Urgency.MEDIUM), actual);
    }

    @Test
    void decideWhenOpenWithHigherUrgencyReturnsDuplicateWithRaisedUrgency() {
        // given
        ExistingIncident existing = new ExistingIncident(IncidentState.OPEN, null, Urgency.LOW);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.MEDIUM, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.DUPLICATE, Urgency.MEDIUM), actual);
    }

    @Test
    void decideWhenOpenWithEqualUrgencyReturnsDuplicateWithNullNewUrgency() {
        // given
        ExistingIncident existing = new ExistingIncident(IncidentState.OPEN, null, Urgency.MEDIUM);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.MEDIUM, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.DUPLICATE, null), actual);
    }

    @Test
    void decideWhenOpenWithLowerUrgencyReturnsDuplicateWithNullNewUrgency() {
        // given
        ExistingIncident existing = new ExistingIncident(IncidentState.OPEN, null, Urgency.HIGH);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.LOW, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.DUPLICATE, null), actual);
    }

    @Test
    void decideWhenResolvedWithinWindowWithHigherUrgencyReturnsReopenWithRaisedUrgency() {
        // given
        Instant resolvedAt = NOW.minus(Duration.ofMinutes(59).plusSeconds(59));
        ExistingIncident existing = new ExistingIncident(IncidentState.RESOLVED, resolvedAt, Urgency.LOW);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.MEDIUM, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.REOPEN, Urgency.MEDIUM), actual);
    }

    @Test
    void decideWhenResolvedWithinWindowWithEqualUrgencyReturnsReopenWithNullNewUrgency() {
        // given
        Instant resolvedAt = NOW.minus(Duration.ofMinutes(30));
        ExistingIncident existing = new ExistingIncident(IncidentState.RESOLVED, resolvedAt, Urgency.MEDIUM);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.MEDIUM, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.REOPEN, null), actual);
    }

    @Test
    void decideWhenResolvedWithinWindowWithLowerUrgencyReturnsReopenWithNullNewUrgency() {
        // given
        Instant resolvedAt = NOW.minus(Duration.ofMinutes(30));
        ExistingIncident existing = new ExistingIncident(IncidentState.RESOLVED, resolvedAt, Urgency.HIGH);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.LOW, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.REOPEN, null), actual);
    }

    @Test
    void decideWhenResolvedAtExactWindowBoundaryReturnsCreateNewWithIncomingUrgency() {
        // given
        Instant resolvedAt = NOW.minus(REOPEN_WINDOW);
        ExistingIncident existing = new ExistingIncident(IncidentState.RESOLVED, resolvedAt, Urgency.HIGH);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.LOW, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.CREATE_NEW, Urgency.LOW), actual);
    }

    @Test
    void decideWhenResolvedPastWindowReturnsCreateNewWithIncomingUrgency() {
        // given
        Instant resolvedAt = NOW.minus(REOPEN_WINDOW.plusSeconds(1));
        ExistingIncident existing = new ExistingIncident(IncidentState.RESOLVED, resolvedAt, Urgency.HIGH);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.LOW, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.CREATE_NEW, Urgency.LOW), actual);
    }

    @Test
    void decideWhenResolvedWithNullResolvedAtReturnsCreateNewWithIncomingUrgency() {
        // given
        ExistingIncident existing = new ExistingIncident(IncidentState.RESOLVED, null, Urgency.HIGH);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.LOW, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.CREATE_NEW, Urgency.LOW), actual);
    }

    @Test
    void decideWhenClosedWithRecentResolvedAtReturnsCreateNewWithIncomingUrgency() {
        // given
        Instant resolvedAt = NOW.minus(Duration.ofMinutes(1));
        ExistingIncident existing = new ExistingIncident(IncidentState.CLOSED, resolvedAt, Urgency.HIGH);

        // when
        DedupeDecision actual = dedupeService.decide(existing, Urgency.LOW, NOW);

        // then
        assertEquals(new DedupeDecision(DedupeAction.CREATE_NEW, Urgency.LOW), actual);
    }
}
