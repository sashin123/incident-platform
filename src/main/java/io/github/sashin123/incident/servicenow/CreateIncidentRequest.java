package io.github.sashin123.incident.servicenow;


import io.github.sashin123.incident.routing.Impact;
import io.github.sashin123.incident.routing.Urgency;

public record CreateIncidentRequest(String shortDescription, String description, String cmdbCi, Impact impact, Urgency urgency, String assignmentGroup, String correlationId) {


}
