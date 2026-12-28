package io.github.sashin123.incident.routing;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AssignmentResolverTest {

    @Test
    void resolveReturnsExactHostAndAlertTypeMatchWhenAlertTypeAlsoExists() {
        // given
        AssignmentResolver resolver = new AssignmentResolver(
                Map.of("web-01:disk_full", "web-ops"),
                Map.of("disk_full", "platform-ops"),
                "triage"
        );

        // when
        String actual = resolver.resolve("web-01", "disk_full");

        // then
        assertEquals("web-ops", actual);
    }

    @Test
    void resolveReturnsAlertTypeMatchWhenNoExactMatch() {
        // given
        AssignmentResolver resolver = new AssignmentResolver(
                Map.of("other-host:disk_full", "web-ops"),
                Map.of("disk_full", "platform-ops"),
                "triage"
        );

        // when
        String actual = resolver.resolve("web-01", "disk_full");

        // then
        assertEquals("platform-ops", actual);
    }

    @Test
    void resolveReturnsDefaultGroupWhenNeitherMapMatches() {
        // given
        AssignmentResolver resolver = new AssignmentResolver(
                Map.of("other-host:cpu_high", "web-ops"),
                Map.of("cpu_high", "platform-ops"),
                "triage"
        );

        // when
        String actual = resolver.resolve("web-01", "disk_full");

        // then
        assertEquals("triage", actual);
    }

    @Test
    void resolveIgnoresMutationToByHostAndAlertTypeMapAfterConstruction() {
        // given
        Map<String, String> byHostAndAlertType = new HashMap<>();
        byHostAndAlertType.put("web-01:disk_full", "web-ops");
        AssignmentResolver resolver = new AssignmentResolver(
                byHostAndAlertType,
                Map.of("disk_full", "platform-ops"),
                "triage"
        );
        byHostAndAlertType.put("web-01:disk_full", "mutated-group");

        // when
        String actual = resolver.resolve("web-01", "disk_full");

        // then
        assertEquals("web-ops", actual);
    }

    @Test
    void resolveIgnoresMutationToByAlertTypeMapAfterConstruction() {
        // given
        Map<String, String> byAlertType = new HashMap<>();
        byAlertType.put("disk_full", "platform-ops");
        AssignmentResolver resolver = new AssignmentResolver(
                Map.of(),
                byAlertType,
                "triage"
        );
        byAlertType.put("disk_full", "mutated-group");

        // when
        String actual = resolver.resolve("web-01", "disk_full");

        // then
        assertEquals("platform-ops", actual);
    }
}
