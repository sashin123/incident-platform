package io.github.sashin123.incident.grouping;

import java.util.Optional;
import java.util.Set;

public interface DependencyLookup {

    Optional<String> findParent(String childHost);

    Set<String> findChildren(String parentHost);
}
