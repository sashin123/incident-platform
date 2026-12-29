package io.github.sashin123.incident.grouping;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroupingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final Duration WINDOW = Duration.ofMinutes(15);

    @Test
    void shouldReparentReturnsTrueWhenUnparentedAndInsideWindow() {
        // given
        GroupingService service = new GroupingService(WINDOW);
        Instant childCreatedAt = NOW.minus(Duration.ofMinutes(14).plusSeconds(59));

        // when
        boolean actual = service.shouldReparent(childCreatedAt, NOW, null);

        // then
        assertTrue(actual);
    }

    @Test
    void shouldReparentReturnsFalseWhenExistingParentIdIsPresent() {
        // given
        GroupingService service = new GroupingService(WINDOW);
        Instant childCreatedAt = NOW.minus(Duration.ofMinutes(5));

        // when
        boolean actual = service.shouldReparent(childCreatedAt, NOW, 42L);

        // then
        assertFalse(actual);
    }

    @Test
    void shouldReparentReturnsFalseWhenChildCreatedAtIsNull() {
        // given
        GroupingService service = new GroupingService(WINDOW);

        // when
        boolean actual = service.shouldReparent(null, NOW, null);

        // then
        assertFalse(actual);
    }

    @Test
    void shouldReparentReturnsFalseAtExactWindowBoundary() {
        // given
        GroupingService service = new GroupingService(WINDOW);
        Instant childCreatedAt = NOW.minus(Duration.ofMinutes(15));

        // when
        boolean actual = service.shouldReparent(childCreatedAt, NOW, null);

        // then
        assertFalse(actual);
    }

    @Test
    void shouldReparentReturnsFalseWhenPastWindow() {
        // given
        GroupingService service = new GroupingService(WINDOW);
        Instant childCreatedAt = NOW.minus(Duration.ofMinutes(15).plusSeconds(1));

        // when
        boolean actual = service.shouldReparent(childCreatedAt, NOW, null);

        // then
        assertFalse(actual);
    }
}
