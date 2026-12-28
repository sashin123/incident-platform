package io.github.sashin123.incident.routing;

public interface CriticalityLookup {
    Criticality lookup(String host);
}
