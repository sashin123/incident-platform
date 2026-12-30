package io.github.sashin123.incident.servicenow;


import io.github.sashin123.incident.dedupe.IncidentState;
import io.github.sashin123.incident.routing.Urgency;

import java.time.Instant;
import java.util.*;

public class FakeServiceNowClient implements ServiceNowClient {

    private final Map<String, FakeIncident> incidents = new LinkedHashMap<>();

    private int nextId = 1;

    private final Map<String, FakeProblem> problems = new LinkedHashMap<>();
    private final Map<String, String> kbArticles = new LinkedHashMap<>();
    private final Map<String, List<String>> attachedKb = new LinkedHashMap<>();
    private int nextProblemId = 1;

    @Override
    public CreatedIncident createIncident(CreateIncidentRequest request) {
        int id = nextId++;
        String sysId = "fake-sys-" + id;
        String number = String.format("INC%07d", id);
        incidents.put(sysId, new FakeIncident(request, IncidentState.OPEN, null, request.urgency(), number));
        return new CreatedIncident(sysId, number);
    }

    @Override
    public Optional<IncidentStatus> getIncidentStatus(String sysId) {
        FakeIncident inc = incidents.get(sysId);
        if (inc == null){
            return Optional.empty();
        }
        return Optional.of(new IncidentStatus(inc.state, inc.resolvedAt));
    }

    @Override
    public void raiseUrgency(String sysId, Urgency urgency) {
        requireIncident(sysId).urgency = urgency;
    }

    @Override
    public void reopen(String sysId, Urgency newUrgency) {
        FakeIncident inc = requireIncident(sysId);
        inc.state = IncidentState.OPEN;
        inc.resolvedAt = null;
        if(newUrgency != null) inc.urgency = newUrgency;
    }

    @Override
    public void setParent(String childSysId, String parentSysId) {
        requireIncident(parentSysId);
        requireIncident(childSysId).parentSysId = parentSysId;
    }

    @Override
    public Optional<CreatedIncident> findByCorrelationId(String correlationId) {
        for(Map.Entry<String, FakeIncident> entry : incidents.entrySet()){
            if (correlationId != null && correlationId.equals(entry.getValue().request.correlationId())){
                return Optional.of(new CreatedIncident(entry.getKey(), entry.getValue().number));
            }
        }
        return Optional.empty();
    }

    @Override
    public CreatedProblem createProblem(CreateProblemRequest request) {
        int id = nextProblemId++;
        String sysId = "fake-prb-sys-" + id;
        String number = String.format("PRB%07d", id);
        problems.put(sysId, new FakeProblem(request, number));
        return new CreatedProblem(sysId, number);
    }

    @Override
    public void linkIncidentToProblem(String incidentSysId, String problemSysId) {
        requireProblem(problemSysId);
        requireIncident(incidentSysId).problemSysId = problemSysId;
    }

    @Override
    public Optional<String> findKbArticleSysId(String kbNumber) {
        return Optional.ofNullable(kbArticles.get(kbNumber));
    }

    @Override
    public void attachKnowledge(String taskSysId, String kbSysId) {
        attachedKb.computeIfAbsent(taskSysId, k -> new ArrayList<>()).add(kbSysId);
    }

    @Override
    public void addProblemWorkNote(String problemSysId, String note) {
        requireProblem(problemSysId).workNotes.add(note);
    }

    public void resolve(String sysId, Instant resolvedAt){
        FakeIncident inc = requireIncident(sysId);
        inc.state = IncidentState.RESOLVED;
        inc.resolvedAt = resolvedAt;
    }
    public void close(String sysId){
        requireIncident(sysId).state = IncidentState.CLOSED;
    }

    public Urgency currentUrgency(String sysId){
        return requireIncident(sysId).urgency;
    }

    private FakeIncident requireIncident(String sysId){
        FakeIncident inc = incidents.get(sysId);
        if(inc == null){
            throw new IllegalArgumentException("Unknown sysId: " + sysId);
        }
        return inc;
    }
    private FakeProblem requireProblem(String sysId){
        FakeProblem prb = problems.get(sysId);
        if(prb == null){
            throw new IllegalArgumentException("Unknown problem sysId: " + sysId);
        }
        return prb;
    }

    private static final class FakeIncident {
        private final CreateIncidentRequest request;
        private IncidentState state;
        private Instant resolvedAt;
        private Urgency urgency;
        private String parentSysId;
        private String problemSysId;
        private final String number;

        FakeIncident(CreateIncidentRequest request, IncidentState state, Instant resolvedAt, Urgency urgency, String number) {
            this.request = request;
            this.state = state;
            this.resolvedAt = resolvedAt;
            this.urgency = urgency;
            this.number = number;
        }
    }

    private static final class FakeProblem{
        private final CreateProblemRequest request;
        private final String number;
        private final List<String> workNotes = new ArrayList<>();


        FakeProblem(CreateProblemRequest request, String number){
            this.request = request;
            this.number = number;
        }
    }

    public String parentSysId(String sysId){
        return requireIncident(sysId).parentSysId;
    }


    public void registerKbArticle(String kbNumber, String kbSysId){
        kbArticles.put(kbNumber, kbSysId);
    }

    public String problemSysId(String incidentSysId){
        return requireIncident(incidentSysId).problemSysId;
    }

    public List<String> attachedKbIds(String taskSysId){
        return List.copyOf(attachedKb.getOrDefault(taskSysId, List.of()));
    }

    public List<String> workNotes(String problemSysId){
        return List.copyOf(requireProblem(problemSysId).workNotes);
    }
}
