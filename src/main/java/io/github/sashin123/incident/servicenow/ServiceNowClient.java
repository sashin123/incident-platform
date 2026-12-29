package io.github.sashin123.incident.servicenow;

import io.github.sashin123.incident.routing.Urgency;

import java.util.Optional;

public interface ServiceNowClient {

    CreatedIncident createIncident(CreateIncidentRequest request);

    Optional<IncidentStatus> getIncidentStatus(String sysId);

    void raiseUrgency(String sysId, Urgency urgency);

    void reopen(String sysId, Urgency newUrgency);

    void setParent(String childSysId, String parentSysId);

    Optional<CreatedIncident> findByCorrelationId(String correlationId);

}
