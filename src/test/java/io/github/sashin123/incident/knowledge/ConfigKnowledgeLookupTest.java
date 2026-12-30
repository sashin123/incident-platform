package io.github.sashin123.incident.knowledge;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigKnowledgeLookupTest {

    @Test
    void findArticleNumberReturnsConfiguredKbNumberForKnownAlertType() {
        // given
        ConfigKnowledgeLookup lookup = new ConfigKnowledgeLookup(Map.of(
                "disk_full", "KB0010001",
                "high_cpu", "KB0010002"
        ));

        // when
        Optional<String> actual = lookup.findArticleNumber("disk_full");

        // then
        assertEquals(Optional.of("KB0010001"), actual);
    }

    @Test
    void findArticleNumberReturnsEmptyForUnknownAlertType() {
        // given
        ConfigKnowledgeLookup lookup = new ConfigKnowledgeLookup(Map.of(
                "disk_full", "KB0010001"
        ));

        // when
        Optional<String> actual = lookup.findArticleNumber("memory_leak");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findArticleNumberReturnsEmptyWhenConfigIsEmpty() {
        // given
        ConfigKnowledgeLookup lookup = new ConfigKnowledgeLookup(Map.of());

        // when
        Optional<String> actual = lookup.findArticleNumber("disk_full");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findArticleNumberIgnoresAdditionToCallerMapAfterConstruction() {
        // given
        Map<String, String> alertTypeToKbNumber = new HashMap<>();
        alertTypeToKbNumber.put("disk_full", "KB0010001");
        ConfigKnowledgeLookup lookup = new ConfigKnowledgeLookup(alertTypeToKbNumber);
        alertTypeToKbNumber.put("high_cpu", "KB0010002");

        // when
        Optional<String> actual = lookup.findArticleNumber("high_cpu");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findArticleNumberIgnoresOverwriteToCallerMapAfterConstruction() {
        // given
        Map<String, String> alertTypeToKbNumber = new HashMap<>();
        alertTypeToKbNumber.put("disk_full", "KB0010001");
        ConfigKnowledgeLookup lookup = new ConfigKnowledgeLookup(alertTypeToKbNumber);
        alertTypeToKbNumber.put("disk_full", "KB9999999");

        // when
        Optional<String> actual = lookup.findArticleNumber("disk_full");

        // then
        assertEquals(Optional.of("KB0010001"), actual);
    }

    @Test
    void findArticleNumberIgnoresRemovalFromCallerMapAfterConstruction() {
        // given
        Map<String, String> alertTypeToKbNumber = new HashMap<>();
        alertTypeToKbNumber.put("disk_full", "KB0010001");
        ConfigKnowledgeLookup lookup = new ConfigKnowledgeLookup(alertTypeToKbNumber);
        alertTypeToKbNumber.remove("disk_full");

        // when
        Optional<String> actual = lookup.findArticleNumber("disk_full");

        // then
        assertEquals(Optional.of("KB0010001"), actual);
    }
}
