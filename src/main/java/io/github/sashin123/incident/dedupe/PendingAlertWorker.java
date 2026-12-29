package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.alert.AlertStatus;
import io.github.sashin123.incident.servicenow.ServiceNowUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class PendingAlertWorker {
    private static final Logger log = LoggerFactory.getLogger(PendingAlertWorker.class);
    private final AlertRepository alertRepository;
    private final AlertProcessor alertProcessor;

    public PendingAlertWorker(AlertRepository alertRepository, AlertProcessor alertProcessor){
        this.alertProcessor = alertProcessor;
        this.alertRepository = alertRepository;
    }

    public int processPending(){
        List<Alert> alerts = alertRepository.findByStatusInOrderByReceivedAtAsc(List.of(AlertStatus.RECEIVED, AlertStatus.PENDING));
        int processed = 0;

        for(Alert alert : alerts){
            try {
                alertProcessor.process(alert);
                processed++;
            } catch (ServiceNowUnavailableException e) {
                log.warn("Leaving alert {} PENDING: {}", alert.getId(), e.getMessage());
                alert.setStatus(AlertStatus.PENDING);
                alertRepository.save(alert);
            }
        }
        return processed;

    }
}
