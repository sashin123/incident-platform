package io.github.sashin123.incident.knowledge;

import java.util.Map;
import java.util.Optional;

public class ConfigKnowledgeLookup implements KnowledgeLookup{

    private final Map<String, String> alertTypeToKbNumber;

    public ConfigKnowledgeLookup(Map<String, String> alertTypeToKbNumber){
        this.alertTypeToKbNumber = Map.copyOf(alertTypeToKbNumber);
    }

    @Override
    public Optional<String> findArticleNumber(String alertType) {
        return Optional.ofNullable(alertTypeToKbNumber.get(alertType));
    }
}
