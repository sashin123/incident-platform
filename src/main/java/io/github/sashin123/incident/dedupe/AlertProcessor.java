package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertOutcome;
import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.alert.AlertStatus;
import io.github.sashin123.incident.routing.*;
import io.github.sashin123.incident.servicenow.CreateIncidentRequest;
import io.github.sashin123.incident.servicenow.CreatedIncident;
import io.github.sashin123.incident.servicenow.IncidentStatus;
import io.github.sashin123.incident.servicenow.ServiceNowClient;

import java.time.Clock;
import java.time.Instant;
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

    public AlertProcessor(AlertRepository alertRepository, IncidentRecordRepository incidentRecordRepository, DedupeService dedupeService, CriticalityLookup criticalityLookup, ImpactUrgencyMapper impactUrgencyMapper, AssignmentResolver assignmentResolver, ServiceNowClient serviceNowClient, Clock clock) {
        this.alertRepository = alertRepository;
        this.incidentRecordRepository = incidentRecordRepository;
        this.dedupeService = dedupeService;
        this.criticalityLookup = criticalityLookup;
        this.impactUrgencyMapper = impactUrgencyMapper;
        this.assignmentResolver = assignmentResolver;
        this.serviceNowClient = serviceNowClient;
        this.clock = clock;
    }

    public AlertOutcome process(Alert alert) {
        Urgency incomingUrgency = impactUrgencyMapper.mapUrgency(alert.getSeverity());
        Optional<IncidentRecord> activeOpt = incidentRecordRepository.findByFingerprintAndActiveTrue(alert.getFingerprint());
        ExistingIncident existing = null;
        if (activeOpt.isPresent()) {
            Optional<IncidentStatus> statusOpt = serviceNowClient.getIncidentStatus(activeOpt.get().getSnSysId());
            if (statusOpt.isPresent()) {
                existing = new ExistingIncident(statusOpt.get().state(), statusOpt.get().resolvedAt(), activeOpt.get().getCurrentUrgency());
            }
        }
        DedupeDecision decision = dedupeService.decide(existing, incomingUrgency, Instant.now(clock));

        if (decision.action() == DedupeAction.CREATE_NEW) {
            if (activeOpt.isPresent()) {
                activeOpt.get().setActive(false);
                incidentRecordRepository.saveAndFlush(activeOpt.get());
            }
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
}
