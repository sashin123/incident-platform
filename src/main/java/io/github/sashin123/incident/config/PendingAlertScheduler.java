package io.github.sashin123.incident.config;

import io.github.sashin123.incident.dedupe.PendingAlertWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "incident.worker.enabled", havingValue = "true")
public class PendingAlertScheduler {

    private static final Logger log = LoggerFactory.getLogger(PendingAlertScheduler.class);

    private final PendingAlertWorker pendingAlertWorker;

    public PendingAlertScheduler(PendingAlertWorker pendingAlertWorker) {
        this.pendingAlertWorker = pendingAlertWorker;
    }

    @Scheduled(fixedDelayString = "${incident.worker.fixed-delay-ms:5000}")
    public void run() {
        int processed = pendingAlertWorker.processPending();
        if (processed > 0) {
            log.info("Processed {} alert(s)", processed);
        }
    }
}
