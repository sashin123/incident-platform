package io.github.sashin123.incident.servicenow;

import com.fasterxml.jackson.annotation.JsonProperty;

record ServiceNowIncidentPayload(
        @JsonProperty("sys_id") String sysId,
        String number,
        String state,
        @JsonProperty("resolved_at") String resolvedAt,
        @JsonProperty("assignment_group") String assignmentGroup,
        String impact,
        String urgency
) {}
