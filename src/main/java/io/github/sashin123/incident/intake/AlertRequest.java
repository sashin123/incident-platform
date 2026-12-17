package io.github.sashin123.incident.intake;

import io.github.sashin123.incident.alert.Severity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record AlertRequest(
        @NotBlank String host,
        @NotBlank String alertType,
        @NotBlank String message,
        @NotNull Severity severity,
        @NotNull Instant timestamp
        ) {}
