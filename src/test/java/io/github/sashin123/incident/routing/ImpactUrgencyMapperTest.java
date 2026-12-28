package io.github.sashin123.incident.routing;

import io.github.sashin123.incident.alert.Severity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImpactUrgencyMapperTest {

    private final ImpactUrgencyMapper mapper = new ImpactUrgencyMapper();

    @Test
    void mapImpactForHighReturnsHigh() {
        // given
        Criticality criticality = Criticality.HIGH;

        // when
        Impact actual = mapper.mapImpact(criticality);

        // then
        assertEquals(Impact.HIGH, actual);
    }

    @Test
    void mapImpactForMediumReturnsMedium() {
        // given
        Criticality criticality = Criticality.MEDIUM;

        // when
        Impact actual = mapper.mapImpact(criticality);

        // then
        assertEquals(Impact.MEDIUM, actual);
    }

    @Test
    void mapImpactForLowReturnsLow() {
        // given
        Criticality criticality = Criticality.LOW;

        // when
        Impact actual = mapper.mapImpact(criticality);

        // then
        assertEquals(Impact.LOW, actual);
    }

    @Test
    void mapUrgencyForCriticalReturnsHigh() {
        // given
        Severity severity = Severity.CRITICAL;

        // when
        Urgency actual = mapper.mapUrgency(severity);

        // then
        assertEquals(Urgency.HIGH, actual);
    }

    @Test
    void mapUrgencyForMajorReturnsMedium() {
        // given
        Severity severity = Severity.MAJOR;

        // when
        Urgency actual = mapper.mapUrgency(severity);

        // then
        assertEquals(Urgency.MEDIUM, actual);
    }

    @Test
    void mapUrgencyForMinorReturnsLow() {
        // given
        Severity severity = Severity.MINOR;

        // when
        Urgency actual = mapper.mapUrgency(severity);

        // then
        assertEquals(Urgency.LOW, actual);
    }

    @Test
    void mapUrgencyForWarningReturnsLow() {
        // given
        Severity severity = Severity.WARNING;

        // when
        Urgency actual = mapper.mapUrgency(severity);

        // then
        assertEquals(Urgency.LOW, actual);
    }
}
