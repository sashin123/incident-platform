package io.github.sashin123.incident.servicenow;

import io.github.sashin123.incident.dedupe.IncidentState;
import io.github.sashin123.incident.routing.Urgency;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class RestServiceNowClient implements ServiceNowClient{
    private final RestClient restClient;

    private static final DateTimeFormatter RESOLVED_AT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public RestServiceNowClient(RestClient restClient){
        this.restClient = restClient;
    }

    private static final Logger log = LoggerFactory.getLogger(RestServiceNowClient.class);

    @Override
    public CreatedIncident createIncident(CreateIncidentRequest request) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("short_description", request.shortDescription());
        body.put("description", request.description());
        body.put("cmdb_ci", request.cmdbCi());
        body.put("impact", String.valueOf(request.impact().code()));
        body.put("urgency", String.valueOf(request.urgency().code()));
        body.put("assignment_group", request.assignmentGroup());
        body.put("correlation_id", request.correlationId());

        ServiceNowResponse<ServiceNowIncidentPayload> response = restClient.post()
                .uri("/api/now/table/incident")
                .body(body)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

        if(response == null || response.result() == null){
            throw new IllegalStateException("ServiceNow createIncident returned an empty response");
        }
        ServiceNowIncidentPayload result = response.result();
        warnIfFieldDropped(result.number(), "assignment_group", body.get("assignment_group"), result.assignmentGroup());
        warnIfFieldDropped(result.number(), "impact", body.get("impact"), result.impact());
        warnIfFieldDropped(result.number(), "urgency", body.get("urgency"), result.urgency());
        return new CreatedIncident(response.result().sysId(), response.result().number());
    }

    @Override
    public Optional<IncidentStatus> getIncidentStatus(String sysId) {
        ServiceNowResponse<ServiceNowIncidentPayload> response;
        try {
            response = restClient.get()
                    .uri("/api/now/table/incident/{sysId}?sysparm_fields=state,resolved_at", sysId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<ServiceNowResponse<ServiceNowIncidentPayload>>() {
                    });
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
        if (response == null || response.result() == null){
            throw new IllegalStateException("ServiceNow getIncidentStatus returned an empty response for sysId: " + sysId);
        }
        IncidentState state = mapState(response.result().state());
        Instant resolvedAt = parseResolvedAt(response.result().resolvedAt());
        return Optional.of(new IncidentStatus(state, resolvedAt));
    }

    @Override
    public void raiseUrgency(String sysId, Urgency urgency) {
        restClient.patch()
                .uri("/api/now/table/incident/{sysId}", sysId)
                .body(Map.of("urgency", String.valueOf(urgency.code())
                ))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public void reopen(String sysId, Urgency newUrgency) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("state", "2");
        if(newUrgency != null){
            body.put("urgency", String.valueOf(newUrgency.code()));
        }
        restClient.patch()
                .uri("/api/now/table/incident/{sysId}", sysId)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public void setParent(String childSysId, String parentSysId) {
        restClient.patch()
                .uri("/api/now/table/incident/{sysId}", childSysId)
                .body(Map.of("parent_incident", parentSysId))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public Optional<CreatedIncident> findByCorrelationId(String correlationId) {
        ServiceNowResponse<List<ServiceNowIncidentPayload>> response = restClient.get()
                .uri("/api/now/table/incident?sysparm_query=correlation_id={id}&sysparm_fields=sys_id,number", correlationId)
                .retrieve()
                .body(new ParameterizedTypeReference<ServiceNowResponse<List<ServiceNowIncidentPayload>>>() {});
        if(response == null || response.result() == null || response.result().isEmpty()){
            return Optional.empty();
        }
        ServiceNowIncidentPayload first = response.result().getFirst();



        return Optional.of(new CreatedIncident(first.sysId(), first.number()));
    }

    @Override
    public CreatedProblem createProblem(CreateProblemRequest request) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("short_description", request.shortDescription());
        body.put("cmdb_ci", request.cmdbCi());
        body.put("assignment_group", request.assignmentGroup());
        ServiceNowResponse<ServiceNowIncidentPayload> response = restClient.post()
                .uri("/api/now/table/problem")
                .body(body)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (response == null || response.result() == null){
            throw new IllegalStateException("ServiceNow createProblem returned an empty response");
        }
        return new CreatedProblem(response.result().sysId(), response.result().number());
    }

    @Override
    public void linkIncidentToProblem(String incidentSysId, String problemSysId) {
        restClient.patch()
                .uri("/api/now/table/incident/{sysId}", incidentSysId)
                .body(Map.of("problem_id", problemSysId))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public Optional<String> findKbArticleSysId(String kbNumber) {
        ServiceNowResponse<List<ServiceNowIncidentPayload>> response = restClient.get()
                .uri("/api/now/table/kb_knowledge?sysparm_query=number={kbNumber}&sysparm_fields=sys_id", kbNumber)
                .retrieve()
                .body(new ParameterizedTypeReference<ServiceNowResponse<List<ServiceNowIncidentPayload>>>() {});
        if (response == null || response.result() == null || response.result().isEmpty()){
            return Optional.empty();
        }
        return Optional.ofNullable(response.result().getFirst().sysId());
    }

    @Override
    public void attachKnowledge(String taskSysId, String kbSysId) {
        restClient.post()
                .uri("/api/now/table/m2m_kb_task")
                .body(Map.of("kb_knowledge", kbSysId, "task", taskSysId))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public void addProblemWorkNote(String problemSysId, String note) {
        restClient.patch()
                .uri("/api/now/table/problem/{sysId}", problemSysId)
                .body(Map.of("work_notes", note))
                .retrieve()
                .toBodilessEntity();
    }

    private static IncidentState mapState(String snState){
        if(snState == null){
            throw new IllegalStateException("ServiceNow incident state is missing");
        }
        return switch(snState){
            case "1", "2", "3" -> IncidentState.OPEN;
            case "6" -> IncidentState.RESOLVED;
            case "7", "8" -> IncidentState.CLOSED;
            default -> throw new IllegalStateException("Unknown ServiceNow Incident state: " + snState);
        };
    }

    private static Instant parseResolvedAt(String resolvedAt){
        if(resolvedAt == null || resolvedAt.isBlank()){
            return null;
        }
        return LocalDateTime.parse(resolvedAt, RESOLVED_AT_FORMAT).toInstant(ZoneOffset.UTC);
    }

    private static void warnIfFieldDropped(String number, String field, String expected, String actual){
        if(expected != null && !expected.equals(actual)){
            log.warn("ServiceNow incident {} returned {}={} instead of {} (possible field-level write ACL)", number, field, actual, expected);
        }
    }


}
