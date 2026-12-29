package io.github.sashin123.incident.servicenow;

import io.github.sashin123.incident.dedupe.IncidentState;
import io.github.sashin123.incident.routing.Impact;
import io.github.sashin123.incident.routing.Urgency;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FakeServiceNowClientTest {

    private static final Instant RESOLVED_AT = Instant.parse("2026-12-28T12:30:00Z");

    private final FakeServiceNowClient client = new FakeServiceNowClient();

    @Test
    void createIncidentAssignsSequentialSysIdsAndNumbers() {
        // given
        CreateIncidentRequest firstRequest = requestWithUrgency(Urgency.MEDIUM);
        CreateIncidentRequest secondRequest = requestWithUrgency(Urgency.HIGH);

        // when
        CreatedIncident first = client.createIncident(firstRequest);
        CreatedIncident second = client.createIncident(secondRequest);

        // then
        assertEquals(new CreatedIncident("fake-sys-1", "INC0000001"), first);
        assertEquals(new CreatedIncident("fake-sys-2", "INC0000002"), second);
    }

    @Test
    void createIncidentInitializesStatusToOpenWithNullResolvedAt() {
        // given
        CreateIncidentRequest request = requestWithUrgency(Urgency.LOW);

        // when
        CreatedIncident created = client.createIncident(request);

        // then
        assertEquals(
                Optional.of(new IncidentStatus(IncidentState.OPEN, null)),
                client.getIncidentStatus(created.sysId())
        );
    }

    @Test
    void createIncidentInitializesCurrentUrgencyFromRequest() {
        // given
        CreateIncidentRequest request = requestWithUrgency(Urgency.MEDIUM);

        // when
        CreatedIncident created = client.createIncident(request);

        // then
        assertEquals(Urgency.MEDIUM, client.currentUrgency(created.sysId()));
    }

    @Test
    void getIncidentStatusReturnsEmptyForUnknownSysId() {
        // given
        String unknownSysId = "missing";

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus(unknownSysId);

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void getIncidentStatusReturnsStatusForMatchingSysIdOnly() {
        // given
        CreatedIncident first = client.createIncident(requestWithUrgency(Urgency.LOW));
        CreatedIncident second = client.createIncident(requestWithUrgency(Urgency.HIGH));
        client.resolve(first.sysId(), RESOLVED_AT);

        // when
        Optional<IncidentStatus> secondStatus = client.getIncidentStatus(second.sysId());

        // then
        assertEquals(Optional.of(new IncidentStatus(IncidentState.OPEN, null)), secondStatus);
    }

    @Test
    void raiseUrgencyUpdatesCurrentUrgency() {
        // given
        CreatedIncident created = client.createIncident(requestWithUrgency(Urgency.LOW));

        // when
        client.raiseUrgency(created.sysId(), Urgency.HIGH);

        // then
        assertEquals(Urgency.HIGH, client.currentUrgency(created.sysId()));
    }

    @Test
    void raiseUrgencyThrowsForUnknownSysId() {
        // given
        String unknownSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.raiseUrgency(unknownSysId, Urgency.HIGH)
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void reopenSetsStateOpenAndClearsResolvedAt() {
        // given
        CreatedIncident created = client.createIncident(requestWithUrgency(Urgency.LOW));
        client.resolve(created.sysId(), RESOLVED_AT);

        // when
        client.reopen(created.sysId(), null);

        // then
        assertEquals(
                Optional.of(new IncidentStatus(IncidentState.OPEN, null)),
                client.getIncidentStatus(created.sysId())
        );
    }

    @Test
    void reopenUpdatesUrgencyWhenNewUrgencyIsProvided() {
        // given
        CreatedIncident created = client.createIncident(requestWithUrgency(Urgency.LOW));
        client.resolve(created.sysId(), RESOLVED_AT);

        // when
        client.reopen(created.sysId(), Urgency.HIGH);

        // then
        assertEquals(Urgency.HIGH, client.currentUrgency(created.sysId()));
    }

    @Test
    void reopenPreservesUrgencyWhenNewUrgencyIsNull() {
        // given
        CreatedIncident created = client.createIncident(requestWithUrgency(Urgency.MEDIUM));
        client.resolve(created.sysId(), RESOLVED_AT);

        // when
        client.reopen(created.sysId(), null);

        // then
        assertEquals(Urgency.MEDIUM, client.currentUrgency(created.sysId()));
    }

    @Test
    void reopenThrowsForUnknownSysId() {
        // given
        String unknownSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.reopen(unknownSysId, Urgency.HIGH)
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void resolveSetsStateResolvedAndRecordsResolvedAt() {
        // given
        CreatedIncident created = client.createIncident(requestWithUrgency(Urgency.LOW));

        // when
        client.resolve(created.sysId(), RESOLVED_AT);

        // then
        assertEquals(
                Optional.of(new IncidentStatus(IncidentState.RESOLVED, RESOLVED_AT)),
                client.getIncidentStatus(created.sysId())
        );
    }

    @Test
    void resolveThrowsForUnknownSysId() {
        // given
        String unknownSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.resolve(unknownSysId, RESOLVED_AT)
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void closeSetsStateClosed() {
        // given
        CreatedIncident created = client.createIncident(requestWithUrgency(Urgency.LOW));

        // when
        client.close(created.sysId());

        // then
        assertEquals(
                Optional.of(new IncidentStatus(IncidentState.CLOSED, null)),
                client.getIncidentStatus(created.sysId())
        );
    }

    @Test
    void closeThrowsForUnknownSysId() {
        // given
        String unknownSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.close(unknownSysId)
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void currentUrgencyThrowsForUnknownSysId() {
        // given
        String unknownSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.currentUrgency(unknownSysId)
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void setParentSetsParentSysIdOnChild() {
        // given
        CreatedIncident parent = client.createIncident(requestWithUrgency(Urgency.HIGH));
        CreatedIncident child = client.createIncident(requestWithUrgency(Urgency.LOW));

        // when
        client.setParent(child.sysId(), parent.sysId());

        // then
        assertEquals(parent.sysId(), client.parentSysId(child.sysId()));
    }

    @Test
    void setParentThrowsForUnknownParentSysId() {
        // given
        CreatedIncident child = client.createIncident(requestWithUrgency(Urgency.LOW));
        String unknownParentSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.setParent(child.sysId(), unknownParentSysId)
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void setParentThrowsForUnknownChildSysId() {
        // given
        CreatedIncident parent = client.createIncident(requestWithUrgency(Urgency.HIGH));
        String unknownChildSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.setParent(unknownChildSysId, parent.sysId())
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void parentSysIdThrowsForUnknownSysId() {
        // given
        String unknownSysId = "missing";

        // when
        IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class,
                () -> client.parentSysId(unknownSysId)
        );

        // then
        assertEquals("Unknown sysId: missing", thrown.getMessage());
    }

    @Test
    void findByCorrelationIdReturnsMatchingIncidentEvenWhenNotFirst() {
        // given
        client.createIncident(requestWithCorrelationId("corr-first"));
        CreatedIncident second = client.createIncident(requestWithCorrelationId("corr-second"));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId("corr-second");

        // then
        assertEquals(Optional.of(second), actual);
    }

    @Test
    void findByCorrelationIdReturnsEmptyWhenNoIncidentMatches() {
        // given
        client.createIncident(requestWithCorrelationId("corr-first"));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId("corr-missing");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findByCorrelationIdReturnsEmptyWhenCorrelationIdIsNull() {
        // given
        client.createIncident(requestWithCorrelationId(null));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId(null);

        // then
        assertEquals(Optional.empty(), actual);
    }

    private static CreateIncidentRequest requestWithUrgency(Urgency urgency) {
        return new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.HIGH,
                urgency,
                "Platform Ops",
                "web-01:cpu_high"
        );
    }

    private static CreateIncidentRequest requestWithCorrelationId(String correlationId) {
        return new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.HIGH,
                Urgency.MEDIUM,
                "Platform Ops",
                correlationId
        );
    }
}
