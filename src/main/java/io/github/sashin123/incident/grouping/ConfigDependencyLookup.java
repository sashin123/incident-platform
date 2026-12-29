package io.github.sashin123.incident.grouping;

import java.util.*;

public class ConfigDependencyLookup implements DependencyLookup{

    private final Map<String, String> childToParent;
    private final Map<String, Set<String>> parentToChildren;

    public ConfigDependencyLookup(Map<String, String> childToParent){
        this.childToParent = Map.copyOf(childToParent);

        Map<String, Set<String>> reverse = new HashMap<>();

        for(Map.Entry<String, String> entry : this.childToParent.entrySet()){
            reverse.computeIfAbsent(entry.getValue(), k -> new HashSet<>()).add(entry.getKey());
        }
        Map<String, Set<String>> immutableReverse = new HashMap<>();
        for(Map.Entry<String, Set<String>> entry : reverse.entrySet()){
            immutableReverse.put(entry.getKey(), Set.copyOf(entry.getValue()));
        }
        this.parentToChildren = Map.copyOf(immutableReverse);
    }


    @Override
    public Optional<String> findParent(String childHost) {
        return Optional.ofNullable(childToParent.get(childHost));
    }

    @Override
    public Set<String> findChildren(String parentHost) {
        return parentToChildren.getOrDefault(parentHost, Set.of());
    }
}
