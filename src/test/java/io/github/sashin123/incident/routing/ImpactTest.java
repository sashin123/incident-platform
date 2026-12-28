package io.github.sashin123.incident.routing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImpactTest {

    @Test
    void codeForHighReturnsOne() {
        // given
        Impact impact = Impact.HIGH;

        // when
        int code = impact.code();

        // then
        assertEquals(1, code);
    }

    @Test
    void codeForMediumReturnsTwo() {
        // given
        Impact impact = Impact.MEDIUM;

        // when
        int code = impact.code();

        // then
        assertEquals(2, code);
    }

    @Test
    void codeForLowReturnsThree() {
        // given
        Impact impact = Impact.LOW;

        // when
        int code = impact.code();

        // then
        assertEquals(3, code);
    }
}
