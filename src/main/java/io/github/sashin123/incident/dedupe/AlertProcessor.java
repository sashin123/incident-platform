package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertOutcome;
import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.alert.AlertStatus;
import io.github.sashin123.incident.grouping.DependencyLookup;
import io.github.sashin123.incident.grouping.GroupingService;
import io.github.sashin123.incident.knowledge.KnowledgeLookup;
import io.github.sashin123.incident.problem.ProblemRecord;
import io.github.sashin123.incident.problem.ProblemRecordRepository;
import io.github.sashin123.incident.problem.ProblemService;
import io.github.sashin123.incident.routing.*;
import io.github.sashin123.incident.servicenow.*;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class AlertProcessor {
    private final AlertRepository alertRepository;
    private final IncidentRecordRepository incidentRecordRepository;
    private final DedupeService dedupeService;
    private final CriticalityLookup criticalityLookup;
    private final ImpactUrgencyMapper impactUrgencyMapper;
    private final AssignmentResolver assignmentResolver;
    private final ServiceNowClient serviceNowClient;
    private final Clock clock;

    private final DependencyLookup dependencyLookup;
    private final GroupingService groupingService;

    private final ProblemRecordRepository problemRecordRepository;
    private final ProblemService problemService;
    private final KnowledgeLookup knowledgeLookup;

    public AlertProcessor(AlertRepository alertRepository, IncidentRecordRepository incidentRecordRepository, DedupeService dedupeService, CriticalityLookup criticalityLookup, ImpactUrgencyMapper impactUrgencyMapper, AssignmentResolver assignmentResolver, ServiceNowClient serviceNowClient, Clock clock, DependencyLookup dependencyLookup, GroupingService groupingService, ProblemRecordRepository problemRecordRepository, ProblemService problemService, KnowledgeLookup knowledgeLookup) {
        this.alertRepository = alertRepository;
        this.incidentRecordRepository = incidentRecordRepository;
        this.dedupeService = dedupeService;
        this.criticalityLookup = criticalityLookup;
        this.impactUrgencyMapper = impactUrgencyMapper;
        this.assignmentResolver = assignmentResolver;
        this.serviceNowClient = serviceNowClient;
        this.clock = clock;
        this.dependencyLookup = dependencyLookup;
        this.groupingService = groupingService;
        this.problemRecordRepository = problemRecordRepository;
        this.problemService = problemService;
        this.knowledgeLookup = knowledgeLookup;
    }

    public AlertOutcome process(Alert alert) {
        Urgency incomingUrgency = impactUrgencyMapper.mapUrgency(alert.getSeverity());
        Optional<IncidentRecord> activeOpt = incidentRecordRepository.findByFingerprintAndActiveTrue(alert.getFingerprint());
        ExistingIncident existing = null;
        Instant now = Instant.now(clock);

        if (activeOpt.isPresent()) {
            IncidentRecord active = activeOpt.get();
            if (active.getSnSysId() == null) {
                Optional<CreatedIncident> found = serviceNowClient.findByCorrelationId(active.getCorrelationId());
                if (found.isPresent()) {
                    active.setSnSysId(found.get().sysId());
                    active.setSnNumber(found.get().number());
                    incidentRecordRepository.save(active);
                    reparentRecentChildren(alert.getHost(), active, now);
                    return markProcessed(alert, AlertOutcome.CREATED, active.getId());
                }
            } else {
                Optional<IncidentStatus> statusOpt = serviceNowClient.getIncidentStatus(active.getSnSysId());
                if (statusOpt.isPresent()) {
                    existing = new ExistingIncident(statusOpt.get().state(), statusOpt.get().resolvedAt(), active.getCurrentUrgency());
                }
            }
        }

        DedupeDecision decision = dedupeService.decide(existing, incomingUrgency, now);

        if (decision.action() == DedupeAction.CREATE_NEW) {
            if (activeOpt.isPresent()) {
                activeOpt.get().setActive(false);
                incidentRecordRepository.saveAndFlush(activeOpt.get());
            }
            Optional<IncidentRecord> openParentOpt = findOpenParent(alert.getHost());
            if(openParentOpt.isPresent()){
                return markProcessed(alert, AlertOutcome.GROUPED, openParentOpt.get().getId());
            };
            Criticality criticality = criticalityLookup.lookup(alert.getHost());
            Impact impact = impactUrgencyMapper.mapImpact(criticality);
            String assignmentGroup = assignmentResolver.resolve(alert.getHost(), alert.getAlertType());

            String correlationId = UUID.randomUUID().toString();

            IncidentRecord record = incidentRecordRepository.saveAndFlush(new IncidentRecord(alert.getFingerprint(), correlationId, incomingUrgency));

            CreateIncidentRequest request = new CreateIncidentRequest(
                    alert.getAlertType() + " on " + alert.getHost(),
                    alert.getMessage(),
                    alert.getHost(),
                    impact,
                    incomingUrgency,
                    assignmentGroup,
                    correlationId
            );
            CreatedIncident created = serviceNowClient.createIncident(request);

            record.setSnSysId(created.sysId());
            record.setSnNumber(created.number());
            incidentRecordRepository.save(record);

            reparentRecentChildren(alert.getHost(), record, now);


            Optional<String> kbSysIdOpt = attachKnowledgeIfConfigured(alert.getAlertType(), created.sysId());
            checkProblemRecurrence(alert, assignmentGroup, kbSysIdOpt, now);
            return markProcessed(alert, AlertOutcome.CREATED, record.getId());


        }
        IncidentRecord active = activeOpt.get();
        if (decision.action() == DedupeAction.DUPLICATE) {
            if (decision.newUrgency() != null) {
                serviceNowClient.raiseUrgency(active.getSnSysId(), decision.newUrgency());
                active.setCurrentUrgency(decision.newUrgency());
                incidentRecordRepository.save(active);
            }
            return markProcessed(alert, AlertOutcome.DUPLICATE, active.getId());

        }
        serviceNowClient.reopen(active.getSnSysId(), decision.newUrgency());
        if(decision.newUrgency() != null){
            active.setCurrentUrgency(decision.newUrgency());
            incidentRecordRepository.save(active);
        }
        return markProcessed(alert, AlertOutcome.REOPENED, active.getId());

    }

    private AlertOutcome markProcessed(Alert alert, AlertOutcome alertOutcome, Long id) {
        alert.setStatus(AlertStatus.PROCESSED);
        alert.setOutcome(alertOutcome);
        alert.setIncidentRecordId(id);
        alertRepository.save(alert);
        return alertOutcome;
    }

    private Optional<IncidentRecord> findOpenParent(String childHost){
        Optional<String> parentHostOpt = dependencyLookup.findParent(childHost);
        if(parentHostOpt.isEmpty()) return Optional.empty();

        List<IncidentRecord> candidates =  incidentRecordRepository.findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNull(parentHostOpt.get() + ":");
        for(IncidentRecord candidate : candidates){
            if (candidate.getSnSysId() == null) {
                continue;
            }
            Optional<IncidentStatus> statusopt = serviceNowClient.getIncidentStatus(candidate.getSnSysId());

            if(statusopt.isPresent() && statusopt.get().state() == IncidentState.OPEN){
                return Optional.of(candidate);
            }
        }
        return Optional.empty();

    }

    private void reparentRecentChildren(String parentHost, IncidentRecord parentRecord, Instant now){
        for (String childHost : dependencyLookup.findChildren(parentHost)){
            List<IncidentRecord> candidates = incidentRecordRepository.findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNull(childHost + ":");

            for(IncidentRecord child : candidates){
                if(groupingService.shouldReparent(child.getCreatedAt(), now, child.getParentIncidentRecordId())){
                    serviceNowClient.setParent(child.getSnSysId(), parentRecord.getSnSysId());
                    child.setParentIncidentRecordId(parentRecord.getId());
                    incidentRecordRepository.save(child);
                }

            }
        }
    }

    private Optional<String> attachKnowledgeIfConfigured(String alertType, String taskSysId){
        Optional<String> kbNumberOpt = knowledgeLookup.findArticleNumber(alertType);
        if(kbNumberOpt.isEmpty()){
            return Optional.empty();
        }
        Optional<String> kbSysIdOpt = serviceNowClient.findKbArticleSysId(kbNumberOpt.get());
        if(kbSysIdOpt.isEmpty()){
            return Optional.empty();
        }
        serviceNowClient.attachKnowledge(taskSysId, kbSysIdOpt.get());
        return kbSysIdOpt;
    }

    private void checkProblemRecurrence(Alert alert, String assignmentGroup, Optional<String> kbSysIdOpt, Instant now){
        Instant since = problemService.windowStart(now);
        List<IncidentRecord> recent = incidentRecordRepository.findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc(alert.getFingerprint(), since);
        if(!problemService.shouldOpenProblem(recent.size())){
            return;
        }
        Optional<ProblemRecord> openProblemOpt = problemRecordRepository.findByFingerprintAndActiveTrue(alert.getFingerprint());
        if(openProblemOpt.isPresent()){
            linkUnlinkedIncidents(recent, openProblemOpt.get());
            return;
        }
        CreatedProblem createdProblem = serviceNowClient.createProblem(new CreateProblemRequest(
                "Recurring " + alert.getAlertType() + " on " + alert.getHost(), alert.getHost(), assignmentGroup
        ));
        ProblemRecord problem = new ProblemRecord(alert.getFingerprint(), now);
        problem.setSnSysId(createdProblem.sysId());
        problem.setSnNumber(createdProblem.number());
        problem = problemRecordRepository.saveAndFlush(problem);

        linkUnlinkedIncidents(recent, problem);

        if(kbSysIdOpt.isPresent()){
            serviceNowClient.attachKnowledge(problem.getSnSysId(), kbSysIdOpt.get());
        }else {
            serviceNowClient.addProblemWorkNote(
                    problem.getSnSysId(),
                    "No KB article exists for " + alert.getAlertType() + "."
            );
        }
    }

    private void linkUnlinkedIncidents(List<IncidentRecord> incidents, ProblemRecord problem){
        for(IncidentRecord inc : incidents){
            if(inc.getSnSysId() != null && inc.getProblemRecordId() == null){
                serviceNowClient.linkIncidentToProblem(inc.getSnSysId(), problem.getSnSysId());
                inc.setProblemRecordId(problem.getId());
                incidentRecordRepository.save(inc);
            }
        }
    }
}
