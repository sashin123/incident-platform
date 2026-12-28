package io.github.sashin123.incident.routing;

import io.github.sashin123.incident.alert.Severity;

public class ImpactUrgencyMapper {

    public Impact mapImpact(Criticality criticality){
        return switch (criticality){
            case HIGH -> Impact.HIGH;
            case MEDIUM -> Impact.MEDIUM;
            case LOW -> Impact.LOW;
        };
    }

    public Urgency mapUrgency(Severity severity){
        return switch (severity){
            case CRITICAL -> Urgency.HIGH;
            case MAJOR -> Urgency.MEDIUM;
            case MINOR, WARNING -> Urgency.LOW;
        };
    }
}
