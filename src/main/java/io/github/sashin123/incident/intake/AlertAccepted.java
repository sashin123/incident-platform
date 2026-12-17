package io.github.sashin123.incident.intake;

import io.github.sashin123.incident.alert.AlertStatus;

public record AlertAccepted(Long id, AlertStatus status) {
}
