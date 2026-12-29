package io.github.sashin123.incident.grouping;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConfigDependencyLookupTest {

    @Test
    void findParentReturnsConfiguredParentForChildHost() {
        // given
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(Map.of(
                "app-prod-01", "db-prod-01",
                "app-prod-02", "db-prod-01"
        ));

        // when
        Optional<String> actual = lookup.findParent("app-prod-01");

        // then
        assertEquals(Optional.of("db-prod-01"), actual);
    }

    @Test
    void findParentReturnsEmptyForUnconfiguredHost() {
        // given
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(Map.of(
                "app-prod-01", "db-prod-01"
        ));

        // when
        Optional<String> actual = lookup.findParent("unknown-host");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findParentReturnsEmptyForParentHostWithNoParent() {
        // given
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(Map.of(
                "app-prod-01", "db-prod-01"
        ));

        // when
        Optional<String> actual = lookup.findParent("db-prod-01");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findChildrenReturnsAllChildrenForParentWithMultipleChildren() {
        // given
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(Map.of(
                "app-prod-01", "db-prod-01",
                "app-prod-02", "db-prod-01"
        ));

        // when
        Set<String> actual = lookup.findChildren("db-prod-01");

        // then
        assertEquals(Set.of("app-prod-01", "app-prod-02"), actual);
    }

    @Test
    void findChildrenReturnsEmptySetForHostWithNoChildren() {
        // given
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(Map.of(
                "app-prod-01", "db-prod-01"
        ));

        // when
        Set<String> actual = lookup.findChildren("app-prod-01");

        // then
        assertEquals(Set.of(), actual);
    }

    @Test
    void findParentReturnsEmptyWhenConfigIsEmpty() {
        // given
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(Map.of());

        // when
        Optional<String> actual = lookup.findParent("app-prod-01");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findParentIgnoresAdditionToCallerMapAfterConstruction() {
        // given
        Map<String, String> childToParent = new HashMap<>();
        childToParent.put("app-prod-01", "db-prod-01");
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(childToParent);
        childToParent.put("app-prod-02", "db-prod-01");

        // when
        Optional<String> actual = lookup.findParent("app-prod-02");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findParentIgnoresOverwriteToCallerMapAfterConstruction() {
        // given
        Map<String, String> childToParent = new HashMap<>();
        childToParent.put("app-prod-01", "db-prod-01");
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(childToParent);
        childToParent.put("app-prod-01", "db-prod-02");

        // when
        Optional<String> actual = lookup.findParent("app-prod-01");

        // then
        assertEquals(Optional.of("db-prod-01"), actual);
    }

    @Test
    void findChildrenIgnoresAdditionToCallerMapAfterConstruction() {
        // given
        Map<String, String> childToParent = new HashMap<>();
        childToParent.put("app-prod-01", "db-prod-01");
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(childToParent);
        childToParent.put("app-prod-02", "db-prod-01");

        // when
        Set<String> actual = lookup.findChildren("db-prod-01");

        // then
        assertEquals(Set.of("app-prod-01"), actual);
    }

    @Test
    void findChildrenReturnsImmutableSet() {
        // given
        ConfigDependencyLookup lookup = new ConfigDependencyLookup(Map.of(
                "app-prod-01", "db-prod-01"
        ));
        Set<String> children = lookup.findChildren("db-prod-01");

        // when / then
        assertThrows(UnsupportedOperationException.class, () -> children.add("app-prod-02"));
    }
}
