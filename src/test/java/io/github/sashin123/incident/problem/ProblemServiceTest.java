package io.github.sashin123.incident.problem;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProblemServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

    @Test
    void windowStartSubtractsSevenDayRecurrenceWindow() {
        // given
        ProblemService service = new ProblemService(3, Duration.ofDays(7));

        // when
        Instant actual = service.windowStart(NOW);

        // then
        assertEquals(Instant.parse("2026-12-23T12:00:00Z"), actual);
    }

    @Test
    void windowStartSubtractsCustomDuration() {
        // given
        ProblemService service = new ProblemService(3, Duration.ofHours(6).plusMinutes(30));

        // when
        Instant actual = service.windowStart(NOW);

        // then
        assertEquals(Instant.parse("2026-12-30T05:30:00Z"), actual);
    }

    @Test
    void shouldOpenProblemReturnsFalseWhenCountIsBelowThreshold() {
        // given
        ProblemService service = new ProblemService(3, Duration.ofDays(7));

        // when
        boolean actual = service.shouldOpenProblem(2);

        // then
        assertFalse(actual);
    }

    @Test
    void shouldOpenProblemReturnsTrueWhenCountEqualsThreshold() {
        // given
        ProblemService service = new ProblemService(3, Duration.ofDays(7));

        // when
        boolean actual = service.shouldOpenProblem(3);

        // then
        assertTrue(actual);
    }

    @Test
    void shouldOpenProblemReturnsTrueWhenCountIsAboveThreshold() {
        // given
        ProblemService service = new ProblemService(3, Duration.ofDays(7));

        // when
        boolean actual = service.shouldOpenProblem(4);

        // then
        assertTrue(actual);
    }

    @Test
    void shouldOpenProblemReturnsFalseWhenThresholdIsOneAndCountIsZero() {
        // given
        ProblemService service = new ProblemService(1, Duration.ofDays(7));

        // when
        boolean actual = service.shouldOpenProblem(0);

        // then
        assertFalse(actual);
    }

    @Test
    void shouldOpenProblemReturnsTrueWhenThresholdIsOneAndCountIsOne() {
        // given
        ProblemService service = new ProblemService(1, Duration.ofDays(7));

        // when
        boolean actual = service.shouldOpenProblem(1);

        // then
        assertTrue(actual);
    }
}
