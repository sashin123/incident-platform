package io.github.sashin123.incident.knowledge;

import java.util.Optional;

public interface KnowledgeLookup {

    Optional<String> findArticleNumber(String alertType);
}
