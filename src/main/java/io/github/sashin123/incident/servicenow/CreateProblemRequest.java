package io.github.sashin123.incident.servicenow;

public record CreateProblemRequest(String shortDescription, String cmdbCi, String assignmentGroup) {
}
