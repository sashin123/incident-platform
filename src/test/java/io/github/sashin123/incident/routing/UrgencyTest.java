package io.github.sashin123.incident.routing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UrgencyTest {

    @Test
    void codeForHighReturnsOne() {
        // given
        Urgency urgency = Urgency.HIGH;

        // when
        int code = urgency.code();

        // then
        assertEquals(1, code);
    }

    @Test
    void codeForMediumReturnsTwo() {
        // given
        Urgency urgency = Urgency.MEDIUM;

        // when
        int code = urgency.code();

        // then
        assertEquals(2, code);
    }

    @Test
    void codeForLowReturnsThree() {
        // given
        Urgency urgency = Urgency.LOW;

        // when
        int code = urgency.code();

        // then
        assertEquals(3, code);
    }

    @Test
    void isHigherThanWhenHighComparedToMediumReturnsTrue() {
        // given
        Urgency urgency = Urgency.HIGH;

        // when
        boolean result = urgency.isHigherThan(Urgency.MEDIUM);

        // then
        assertTrue(result);
    }

    @Test
    void isHigherThanWhenHighComparedToLowReturnsTrue() {
        // given
        Urgency urgency = Urgency.HIGH;

        // when
        boolean result = urgency.isHigherThan(Urgency.LOW);

        // then
        assertTrue(result);
    }

    @Test
    void isHigherThanWhenMediumComparedToLowReturnsTrue() {
        // given
        Urgency urgency = Urgency.MEDIUM;

        // when
        boolean result = urgency.isHigherThan(Urgency.LOW);

        // then
        assertTrue(result);
    }

    @Test
    void isHigherThanWhenHighComparedToHighReturnsFalse() {
        // given
        Urgency urgency = Urgency.HIGH;

        // when
        boolean result = urgency.isHigherThan(Urgency.HIGH);

        // then
        assertFalse(result);
    }

    @Test
    void isHigherThanWhenMediumComparedToMediumReturnsFalse() {
        // given
        Urgency urgency = Urgency.MEDIUM;

        // when
        boolean result = urgency.isHigherThan(Urgency.MEDIUM);

        // then
        assertFalse(result);
    }

    @Test
    void isHigherThanWhenLowComparedToLowReturnsFalse() {
        // given
        Urgency urgency = Urgency.LOW;

        // when
        boolean result = urgency.isHigherThan(Urgency.LOW);

        // then
        assertFalse(result);
    }

    @Test
    void isHigherThanWhenMediumComparedToHighReturnsFalse() {
        // given
        Urgency urgency = Urgency.MEDIUM;

        // when
        boolean result = urgency.isHigherThan(Urgency.HIGH);

        // then
        assertFalse(result);
    }

    @Test
    void isHigherThanWhenLowComparedToHighReturnsFalse() {
        // given
        Urgency urgency = Urgency.LOW;

        // when
        boolean result = urgency.isHigherThan(Urgency.HIGH);

        // then
        assertFalse(result);
    }

    @Test
    void isHigherThanWhenLowComparedToMediumReturnsFalse() {
        // given
        Urgency urgency = Urgency.LOW;

        // when
        boolean result = urgency.isHigherThan(Urgency.MEDIUM);

        // then
        assertFalse(result);
    }
}
