package io.github.sashin123.incident.config;

import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.dedupe.AlertProcessor;
import io.github.sashin123.incident.dedupe.DedupeService;
import io.github.sashin123.incident.dedupe.IncidentRecordRepository;
import io.github.sashin123.incident.dedupe.PendingAlertWorker;
import io.github.sashin123.incident.grouping.ConfigDependencyLookup;
import io.github.sashin123.incident.grouping.DependencyLookup;
import io.github.sashin123.incident.grouping.GroupingService;
import io.github.sashin123.incident.knowledge.ConfigKnowledgeLookup;
import io.github.sashin123.incident.knowledge.KnowledgeLookup;
import io.github.sashin123.incident.problem.ProblemRecordRepository;
import io.github.sashin123.incident.problem.ProblemService;
import io.github.sashin123.incident.routing.AssignmentResolver;
import io.github.sashin123.incident.routing.ConfigCriticalityLookup;
import io.github.sashin123.incident.routing.CriticalityLookup;
import io.github.sashin123.incident.routing.ImpactUrgencyMapper;
import io.github.sashin123.incident.servicenow.FakeServiceNowClient;
import io.github.sashin123.incident.servicenow.RestServiceNowClient;
import io.github.sashin123.incident.servicenow.RetryPolicy;
import io.github.sashin123.incident.servicenow.RetryingServiceNowClient;
import io.github.sashin123.incident.servicenow.ServiceNowClient;
import io.github.sashin123.incident.servicenow.ServiceNowRestClientFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.concurrent.ThreadLocalRandom;

@Configuration
@EnableConfigurationProperties(IncidentProperties.class)
public class IncidentConfiguration {

    private static final Logger log = LoggerFactory.getLogger(IncidentConfiguration.class);

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public DedupeService dedupeService(IncidentProperties properties) {
        return new DedupeService(properties.getReopenWindow());
    }

    @Bean
    public GroupingService groupingService(IncidentProperties properties) {
        return new GroupingService(properties.getReparentWindow());
    }

    @Bean
    public ImpactUrgencyMapper impactUrgencyMapper() {
        return new ImpactUrgencyMapper();
    }

    @Bean
    public CriticalityLookup criticalityLookup(IncidentProperties properties) {
        return new ConfigCriticalityLookup(properties.getHostCriticalities());
    }

    @Bean
    public DependencyLookup dependencyLookup(IncidentProperties properties) {
        return new ConfigDependencyLookup(properties.getDependencies());
    }

    @Bean
    public AssignmentResolver assignmentResolver(IncidentProperties properties) {
        return new AssignmentResolver(
                properties.getAssignmentsByHostAndAlertType(),
                properties.getAssignmentsByAlertType(),
                properties.getDefaultAssignmentGroup()
        );
    }

    @Bean
    public ProblemService problemService(IncidentProperties properties) {
        return new ProblemService(
                properties.getProblemRecurrenceThreshold(),
                properties.getProblemRecurrenceWindow()
        );
    }

    @Bean
    public KnowledgeLookup knowledgeLookup(IncidentProperties properties) {
        return new ConfigKnowledgeLookup(properties.getKnowledgeArticles());
    }

    @Bean
    public RetryPolicy retryPolicy(IncidentProperties properties) {
        IncidentProperties.ServiceNow sn = properties.getServicenow();
        return new RetryPolicy(
                sn.getMaxAttempts(),
                sn.getRetryBaseDelay(),
                () -> ThreadLocalRandom.current().nextDouble()
        );
    }

    @Bean
    public ServiceNowClient serviceNowClient(IncidentProperties properties, RetryPolicy retryPolicy) {
        IncidentProperties.ServiceNow sn = properties.getServicenow();
        if ("rest".equalsIgnoreCase(sn.getMode())) {
            if (sn.getBaseUrl() == null || sn.getBaseUrl().isBlank()) {
                throw new IllegalStateException("incident.servicenow.base-url must be set when incident.servicenow.mode=rest");
            }
            log.info("Using RestServiceNowClient (wrapped in RetryingServiceNowClient) targeting {}", sn.getBaseUrl());
            RestClient restClient = ServiceNowRestClientFactory.create(
                    sn.getBaseUrl(),
                    sn.getUsername(),
                    sn.getPassword(),
                    sn.getConnectTimeout(),
                    sn.getReadTimeout()
            );
            return new RetryingServiceNowClient(
                    new RestServiceNowClient(restClient),
                    retryPolicy,
                    duration -> {
                        try {
                            Thread.sleep(duration);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Interrupted while retrying ServiceNow call", e);
                        }
                    }
            );
        }

        log.info("Using FakeServiceNowClient (set incident.servicenow.mode=rest to connect to ServiceNow)");
        FakeServiceNowClient fake = new FakeServiceNowClient();
        // Seed fake KB entries matching incident.knowledge-articles for local end-to-end runs
        int i = 1;
        for (String kbNumber : properties.getKnowledgeArticles().values()) {
            fake.registerKbArticle(kbNumber, "fake-kb-sys-" + i++);
        }
        return fake;
    }

    @Bean
    public AlertProcessor alertProcessor(
            AlertRepository alertRepository,
            IncidentRecordRepository incidentRecordRepository,
            DedupeService dedupeService,
            CriticalityLookup criticalityLookup,
            ImpactUrgencyMapper impactUrgencyMapper,
            AssignmentResolver assignmentResolver,
            ServiceNowClient serviceNowClient,
            Clock clock,
            DependencyLookup dependencyLookup,
            GroupingService groupingService,
            ProblemRecordRepository problemRecordRepository,
            ProblemService problemService,
            KnowledgeLookup knowledgeLookup
    ) {
        return new AlertProcessor(
                alertRepository,
                incidentRecordRepository,
                dedupeService,
                criticalityLookup,
                impactUrgencyMapper,
                assignmentResolver,
                serviceNowClient,
                clock,
                dependencyLookup,
                groupingService,
                problemRecordRepository,
                problemService,
                knowledgeLookup
        );
    }

    @Bean
    public PendingAlertWorker pendingAlertWorker(AlertRepository alertRepository, AlertProcessor alertProcessor) {
        return new PendingAlertWorker(alertRepository, alertProcessor);
    }
}
