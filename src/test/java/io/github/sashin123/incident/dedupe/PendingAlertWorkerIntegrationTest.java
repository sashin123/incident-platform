package io.github.sashin123.incident.dedupe;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertOutcome;
import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.alert.AlertStatus;
import io.github.sashin123.incident.alert.Severity;
import io.github.sashin123.incident.grouping.ConfigDependencyLookup;
import io.github.sashin123.incident.grouping.GroupingService;
import io.github.sashin123.incident.knowledge.ConfigKnowledgeLookup;
import io.github.sashin123.incident.problem.ProblemRecordRepository;
import io.github.sashin123.incident.problem.ProblemService;
import io.github.sashin123.incident.routing.AssignmentResolver;
import io.github.sashin123.incident.routing.ConfigCriticalityLookup;
import io.github.sashin123.incident.routing.Criticality;
import io.github.sashin123.incident.routing.ImpactUrgencyMapper;
import io.github.sashin123.incident.servicenow.RestServiceNowClient;
import io.github.sashin123.incident.servicenow.RetryPolicy;
import io.github.sashin123.incident.servicenow.RetryingServiceNowClient;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class PendingAlertWorkerIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true))
            .build();

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private IncidentRecordRepository incidentRecordRepository;

    @Autowired
    private ProblemRecordRepository problemRecordRepository;

    @PersistenceContext
    private EntityManager entityManager;

    private PendingAlertWorker worker;

    @BeforeEach
    void setUp() {
        entityManager.createNativeQuery("DELETE FROM alert").executeUpdate();
        entityManager.createNativeQuery("DELETE FROM incident_record").executeUpdate();
        entityManager.flush();
        entityManager.clear();

        RestClient restClient = RestClient.builder()
                .baseUrl(wireMock.baseUrl())
                .build();
        RestServiceNowClient restServiceNowClient = new RestServiceNowClient(restClient);
        RetryingServiceNowClient retryingClient = new RetryingServiceNowClient(
                restServiceNowClient,
                new RetryPolicy(2, Duration.ofMillis(1), () -> 0.5),
                d -> {}
        );
        AlertProcessor processor = new AlertProcessor(
                alertRepository,
                incidentRecordRepository,
                new DedupeService(Duration.ofHours(1)),
                new ConfigCriticalityLookup(Map.of("host-a", Criticality.HIGH, "host-b", Criticality.MEDIUM)),
                new ImpactUrgencyMapper(),
                new AssignmentResolver(Map.of(), Map.of(), "Service Desk"),
                retryingClient,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new ConfigDependencyLookup(Map.of()),
                new GroupingService(Duration.ofMinutes(15)),
                problemRecordRepository,
                new ProblemService(3, Duration.ofDays(7)),
                new ConfigKnowledgeLookup(Map.of()));
        worker = new PendingAlertWorker(alertRepository, processor);
    }

    @Test
    void processPendingHandlesReceivedAndPendingInReceivedAtOrderAndIgnoresProcessedAndFailed() {
        // given
        Alert processedOld = alertRepository.saveAndFlush(new Alert("host-done", "CPU_HIGH", "Already done", Severity.MINOR, NOW));
        processedOld.setStatus(AlertStatus.PROCESSED);
        processedOld.setOutcome(AlertOutcome.DUPLICATE);
        alertRepository.saveAndFlush(processedOld);
        updateReceivedAt(processedOld.getId(), NOW.minus(Duration.ofMinutes(30)));

        Alert failedOld = alertRepository.saveAndFlush(new Alert("host-failed", "DISK_FULL", "Permanently failed", Severity.MAJOR, NOW));
        failedOld.setStatus(AlertStatus.FAILED);
        alertRepository.saveAndFlush(failedOld);
        updateReceivedAt(failedOld.getId(), NOW.minus(Duration.ofMinutes(25)));

        // Insert receivedNewer before pendingOlder so insertion order differs from receivedAt order.
        Alert receivedNewer = alertRepository.saveAndFlush(new Alert("host-b", "MEM_HIGH", "Memory high", Severity.MAJOR, NOW));
        updateReceivedAt(receivedNewer.getId(), NOW.minus(Duration.ofMinutes(5)));

        Alert pendingOlder = alertRepository.saveAndFlush(new Alert("host-a", "CPU_HIGH", "CPU high", Severity.CRITICAL, NOW));
        pendingOlder.setStatus(AlertStatus.PENDING);
        alertRepository.saveAndFlush(pendingOlder);
        updateReceivedAt(pendingOlder.getId(), NOW.minus(Duration.ofMinutes(10)));

        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("order")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-first",
                            "number": "INC0001001"
                          }
                        }
                        """))
                .willSetStateTo("second"));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("order")
                .whenScenarioStateIs("second")
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-second",
                            "number": "INC0001002"
                          }
                        }
                        """)));

        // when
        int processedCount = worker.processPending();
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(2, processedCount);

        Alert reloadedOlder = alertRepository.findById(pendingOlder.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, reloadedOlder.getStatus());
        assertEquals(AlertOutcome.CREATED, reloadedOlder.getOutcome());
        IncidentRecord firstRecord = incidentRecordRepository.findById(reloadedOlder.getIncidentRecordId()).orElseThrow();
        assertEquals("sn-first", firstRecord.getSnSysId());
        assertEquals("INC0001001", firstRecord.getSnNumber());

        Alert reloadedNewer = alertRepository.findById(receivedNewer.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, reloadedNewer.getStatus());
        assertEquals(AlertOutcome.CREATED, reloadedNewer.getOutcome());
        IncidentRecord secondRecord = incidentRecordRepository.findById(reloadedNewer.getIncidentRecordId()).orElseThrow();
        assertEquals("sn-second", secondRecord.getSnSysId());
        assertEquals("INC0001002", secondRecord.getSnNumber());

        Alert reloadedProcessed = alertRepository.findById(processedOld.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, reloadedProcessed.getStatus());
        assertEquals(AlertOutcome.DUPLICATE, reloadedProcessed.getOutcome());
        assertNull(reloadedProcessed.getIncidentRecordId());

        Alert reloadedFailed = alertRepository.findById(failedOld.getId()).orElseThrow();
        assertEquals(AlertStatus.FAILED, reloadedFailed.getStatus());
        assertNull(reloadedFailed.getOutcome());
        assertNull(reloadedFailed.getIncidentRecordId());

        wireMock.verify(2, postRequestedFor(urlEqualTo("/api/now/table/incident")));
    }

    @Test
    void processPendingMarksAlertPendingOnPersistent503AndContinuesBatch() {
        // given
        Alert failingAlert = alertRepository.saveAndFlush(new Alert("host-fail", "CPU_HIGH", "Failing host", Severity.CRITICAL, NOW));
        updateReceivedAt(failingAlert.getId(), NOW.minus(Duration.ofMinutes(10)));

        Alert okAlert = alertRepository.saveAndFlush(new Alert("host-ok", "CPU_HIGH", "Healthy create", Severity.MAJOR, NOW));
        updateReceivedAt(okAlert.getId(), NOW.minus(Duration.ofMinutes(5)));

        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": []
                        }
                        """)));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(matchingJsonPath("$.cmdb_ci", equalTo("host-fail")))
                .willReturn(aResponse().withStatus(503)));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(matchingJsonPath("$.cmdb_ci", equalTo("host-ok")))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-ok-001",
                            "number": "INC0002002"
                          }
                        }
                        """)));

        // when
        int processedCount = worker.processPending();
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(1, processedCount);

        Alert reloadedFail = alertRepository.findById(failingAlert.getId()).orElseThrow();
        assertEquals(AlertStatus.PENDING, reloadedFail.getStatus());
        assertNull(reloadedFail.getOutcome());
        assertNull(reloadedFail.getIncidentRecordId());

        IncidentRecord failRecord = incidentRecordRepository.findByFingerprintAndActiveTrue("host-fail:CPU_HIGH").orElseThrow();
        assertTrue(failRecord.isActive());
        assertNull(failRecord.getSnSysId());
        assertNull(failRecord.getSnNumber());

        Alert reloadedOk = alertRepository.findById(okAlert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, reloadedOk.getStatus());
        assertEquals(AlertOutcome.CREATED, reloadedOk.getOutcome());
        IncidentRecord okRecord = incidentRecordRepository.findById(reloadedOk.getIncidentRecordId()).orElseThrow();
        assertEquals("sn-ok-001", okRecord.getSnSysId());
        assertEquals("INC0002002", okRecord.getSnNumber());

        wireMock.verify(2, postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(matchingJsonPath("$.cmdb_ci", equalTo("host-fail"))));
        wireMock.verify(1, getRequestedFor(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=" + failRecord.getCorrelationId()))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number")));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(matchingJsonPath("$.cmdb_ci", equalTo("host-ok"))));
    }

    @Test
    void processPendingRecoversAfterOutageWhenSecondRunFindsEmptyCorrelationIdAndPostSucceeds() {
        // given
        Alert alert = alertRepository.saveAndFlush(new Alert("host-a", "CPU_HIGH", "Transient outage", Severity.CRITICAL, NOW));
        updateReceivedAt(alert.getId(), NOW.minus(Duration.ofMinutes(10)));

        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(aResponse().withStatus(503)));
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .willReturn(aResponse().withStatus(503)));

        // when (outage)
        int firstRunCount = worker.processPending();
        entityManager.flush();
        entityManager.clear();

        // then (left PENDING with empty local incident record)
        assertEquals(0, firstRunCount);
        Alert afterOutage = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PENDING, afterOutage.getStatus());
        assertNull(afterOutage.getOutcome());
        assertNull(afterOutage.getIncidentRecordId());

        IncidentRecord firstRecord = incidentRecordRepository.findByFingerprintAndActiveTrue("host-a:CPU_HIGH").orElseThrow();
        assertNotNull(firstRecord.getCorrelationId());
        assertNull(firstRecord.getSnSysId());
        assertNull(firstRecord.getSnNumber());

        // given (recovery)
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=" + firstRecord.getCorrelationId()))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .willReturn(okJson("""
                        {
                          "result": []
                        }
                        """)));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-recovered-001",
                            "number": "INC0009999"
                          }
                        }
                        """)));

        // when (recovery)
        int secondRunCount = worker.processPending();
        entityManager.flush();
        entityManager.clear();

        // then (processed and created with new record)
        assertEquals(1, secondRunCount);
        Alert afterRecovery = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, afterRecovery.getStatus());
        assertEquals(AlertOutcome.CREATED, afterRecovery.getOutcome());

        IncidentRecord oldRecord = incidentRecordRepository.findById(firstRecord.getId()).orElseThrow();
        assertFalse(oldRecord.isActive());

        IncidentRecord recoveredRecord = incidentRecordRepository.findByFingerprintAndActiveTrue("host-a:CPU_HIGH").orElseThrow();
        assertNotEquals(firstRecord.getId(), recoveredRecord.getId());
        assertEquals("sn-recovered-001", recoveredRecord.getSnSysId());
        assertEquals("INC0009999", recoveredRecord.getSnNumber());
        assertEquals(recoveredRecord.getId(), afterRecovery.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=" + firstRecord.getCorrelationId()))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number")));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
    }

    private void updateReceivedAt(Long alertId, Instant receivedAt) {
        int updated = entityManager.createNativeQuery(
                        "UPDATE alert SET received_at = :receivedAt WHERE id = :id")
                .setParameter("receivedAt", receivedAt)
                .setParameter("id", alertId)
                .executeUpdate();
        assertEquals(1, updated);
        entityManager.flush();
        entityManager.clear();
    }
}
