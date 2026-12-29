package io.github.sashin123.incident.dedupe;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertOutcome;
import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.alert.AlertStatus;
import io.github.sashin123.incident.alert.Severity;
import io.github.sashin123.incident.routing.AssignmentResolver;
import io.github.sashin123.incident.routing.ConfigCriticalityLookup;
import io.github.sashin123.incident.routing.Criticality;
import io.github.sashin123.incident.routing.ImpactUrgencyMapper;
import io.github.sashin123.incident.routing.Urgency;
import io.github.sashin123.incident.servicenow.RestServiceNowClient;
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
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class AlertProcessorIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final String HOST = "web-01";
    private static final String ALERT_TYPE = "CPU_HIGH";
    private static final String FINGERPRINT = HOST + ":" + ALERT_TYPE;
    private static final String MESSAGE = "CPU usage exceeded 95% for 5m";
    private static final String ASSIGNMENT_GROUP = "Platform Ops";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true))
            .build();

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private IncidentRecordRepository incidentRecordRepository;

    @PersistenceContext
    private EntityManager entityManager;

    private AlertProcessor processor;

    @BeforeEach
    void setUp() {
        RestClient restClient = RestClient.builder()
                .baseUrl(wireMock.baseUrl())
                .build();
        RestServiceNowClient serviceNowClient = new RestServiceNowClient(restClient);
        processor = new AlertProcessor(
                alertRepository,
                incidentRecordRepository,
                new DedupeService(Duration.ofHours(1)),
                new ConfigCriticalityLookup(Map.of(HOST, Criticality.HIGH)),
                new ImpactUrgencyMapper(),
                new AssignmentResolver(Map.of(FINGERPRINT, ASSIGNMENT_GROUP), Map.of(), "Service Desk"),
                serviceNowClient,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void processWithNoActiveIncidentCreatesIncidentAndMarksAlertProcessed() {
        // given
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.CRITICAL, NOW));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-new-001",
                            "number": "INC0001001"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord savedRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(FINGERPRINT).orElseThrow();
        assertNotNull(savedRecord.getId());
        assertNotNull(savedRecord.getCorrelationId());
        assertDoesNotThrow(() -> UUID.fromString(savedRecord.getCorrelationId()));
        assertEquals("sn-new-001", savedRecord.getSnSysId());
        assertEquals("INC0001001", savedRecord.getSnNumber());
        assertEquals(Urgency.HIGH, savedRecord.getCurrentUrgency());
        assertTrue(savedRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(savedRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(0, getRequestedFor(anyUrl()));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(equalToJson("""
                        {
                          "short_description": "CPU_HIGH on web-01",
                          "description": "CPU usage exceeded 95%% for 5m",
                          "cmdb_ci": "web-01",
                          "impact": "1",
                          "urgency": "1",
                          "assignment_group": "Platform Ops",
                          "correlation_id": "%s"
                        }
                        """.formatted(savedRecord.getCorrelationId()), false, false)));
    }

    @Test
    void processWhenActiveIncidentIsOpenAndSeverityNotHigherMarksDuplicateWithoutPatch() {
        // given
        IncidentRecord existing = saveActiveIncident("sn-open-001", "INC0002001", "corr-open-001", Urgency.MEDIUM);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.MAJOR, NOW));
        String statusUrl = "/api/now/table/incident/sn-open-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(statusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "2",
                            "resolved_at": ""
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.DUPLICATE, outcome);
        IncidentRecord reloadedRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertEquals(Urgency.MEDIUM, reloadedRecord.getCurrentUrgency());
        assertTrue(reloadedRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.DUPLICATE, savedAlert.getOutcome());
        assertEquals(existing.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(statusUrl)));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
        wireMock.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void processWhenActiveIncidentIsOpenAndSeverityHigherRaisesUrgencyAndMarksDuplicate() {
        // given
        IncidentRecord existing = saveActiveIncident("sn-open-002", "INC0002002", "corr-open-002", Urgency.LOW);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.CRITICAL, NOW));
        String statusUrl = "/api/now/table/incident/sn-open-002?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(statusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "1",
                            "resolved_at": ""
                          }
                        }
                        """)));
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/sn-open-002"))
                .willReturn(ok()));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.DUPLICATE, outcome);
        IncidentRecord reloadedRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertEquals(Urgency.HIGH, reloadedRecord.getCurrentUrgency());
        assertTrue(reloadedRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.DUPLICATE, savedAlert.getOutcome());
        assertEquals(existing.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(statusUrl)));
        wireMock.verify(1, patchRequestedFor(urlEqualTo("/api/now/table/incident/sn-open-002"))
                .withRequestBody(equalToJson("""
                        {
                          "urgency": "1"
                        }
                        """, false, false)));
        wireMock.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void processWhenActiveIncidentIsResolvedInsideWindowAndSeverityNotHigherReopensWithoutUrgencyChange() {
        // given
        IncidentRecord existing = saveActiveIncident("sn-res-001", "INC0003001", "corr-res-001", Urgency.MEDIUM);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.MAJOR, NOW));
        String statusUrl = "/api/now/table/incident/sn-res-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(statusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "6",
                            "resolved_at": "2026-12-29 11:30:00"
                          }
                        }
                        """)));
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/sn-res-001"))
                .willReturn(ok()));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.REOPENED, outcome);
        IncidentRecord reloadedRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertEquals(Urgency.MEDIUM, reloadedRecord.getCurrentUrgency());
        assertTrue(reloadedRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.REOPENED, savedAlert.getOutcome());
        assertEquals(existing.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(statusUrl)));
        wireMock.verify(1, patchRequestedFor(urlEqualTo("/api/now/table/incident/sn-res-001"))
                .withRequestBody(equalToJson("""
                        {
                          "state": "2"
                        }
                        """, false, false)));
        wireMock.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void processWhenActiveIncidentIsResolvedInsideWindowAndSeverityHigherReopensAndRaisesUrgency() {
        // given
        IncidentRecord existing = saveActiveIncident("sn-res-002", "INC0003002", "corr-res-002", Urgency.LOW);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.CRITICAL, NOW));
        String statusUrl = "/api/now/table/incident/sn-res-002?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(statusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "6",
                            "resolved_at": "2026-12-29 11:15:00"
                          }
                        }
                        """)));
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/sn-res-002"))
                .willReturn(ok()));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.REOPENED, outcome);
        IncidentRecord reloadedRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertEquals(Urgency.HIGH, reloadedRecord.getCurrentUrgency());
        assertTrue(reloadedRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.REOPENED, savedAlert.getOutcome());
        assertEquals(existing.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(statusUrl)));
        wireMock.verify(1, patchRequestedFor(urlEqualTo("/api/now/table/incident/sn-res-002"))
                .withRequestBody(equalToJson("""
                        {
                          "state": "2",
                          "urgency": "1"
                        }
                        """, false, false)));
        wireMock.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void processWhenActiveIncidentIsClosedDeactivatesOldAndCreatesNewIncident() {
        // given
        IncidentRecord existing = saveActiveIncident("sn-closed-001", "INC0004001", "corr-closed-001", Urgency.LOW);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.MAJOR, NOW));
        String statusUrl = "/api/now/table/incident/sn-closed-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(statusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "7",
                            "resolved_at": ""
                          }
                        }
                        """)));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-new-002",
                            "number": "INC0004002"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord oldRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertFalse(oldRecord.isActive());

        IncidentRecord newRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(FINGERPRINT).orElseThrow();
        assertNotEquals(existing.getId(), newRecord.getId());
        assertDoesNotThrow(() -> UUID.fromString(newRecord.getCorrelationId()));
        assertEquals("sn-new-002", newRecord.getSnSysId());
        assertEquals("INC0004002", newRecord.getSnNumber());
        assertEquals(Urgency.MEDIUM, newRecord.getCurrentUrgency());
        assertTrue(newRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(newRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(statusUrl)));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(equalToJson("""
                        {
                          "short_description": "CPU_HIGH on web-01",
                          "description": "CPU usage exceeded 95%% for 5m",
                          "cmdb_ci": "web-01",
                          "impact": "1",
                          "urgency": "2",
                          "assignment_group": "Platform Ops",
                          "correlation_id": "%s"
                        }
                        """.formatted(newRecord.getCorrelationId()), false, false)));
    }

    @Test
    void processWhenActiveIncidentIsResolvedPastWindowDeactivatesOldAndCreatesNewIncident() {
        // given
        IncidentRecord existing = saveActiveIncident("sn-expired-001", "INC0005001", "corr-expired-001", Urgency.LOW);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.CRITICAL, NOW));
        String statusUrl = "/api/now/table/incident/sn-expired-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(statusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "6",
                            "resolved_at": "2026-12-29 10:59:59"
                          }
                        }
                        """)));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-new-003",
                            "number": "INC0005002"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord oldRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertFalse(oldRecord.isActive());

        IncidentRecord newRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(FINGERPRINT).orElseThrow();
        assertNotEquals(existing.getId(), newRecord.getId());
        assertDoesNotThrow(() -> UUID.fromString(newRecord.getCorrelationId()));
        assertEquals("sn-new-003", newRecord.getSnSysId());
        assertEquals("INC0005002", newRecord.getSnNumber());
        assertEquals(Urgency.HIGH, newRecord.getCurrentUrgency());
        assertTrue(newRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(newRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(statusUrl)));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(equalToJson("""
                        {
                          "short_description": "CPU_HIGH on web-01",
                          "description": "CPU usage exceeded 95%% for 5m",
                          "cmdb_ci": "web-01",
                          "impact": "1",
                          "urgency": "1",
                          "assignment_group": "Platform Ops",
                          "correlation_id": "%s"
                        }
                        """.formatted(newRecord.getCorrelationId()), false, false)));
    }

    @Test
    void processWhenActiveIncidentReturnsNotFoundDeactivatesStaleRowAndCreatesNewIncident() {
        // given
        IncidentRecord existing = saveActiveIncident("sn-missing-001", "INC0006001", "corr-missing-001", Urgency.LOW);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.MINOR, NOW));
        String statusUrl = "/api/now/table/incident/sn-missing-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(statusUrl))
                .willReturn(notFound()));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-new-004",
                            "number": "INC0006002"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord oldRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertFalse(oldRecord.isActive());

        IncidentRecord newRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(FINGERPRINT).orElseThrow();
        assertNotEquals(existing.getId(), newRecord.getId());
        assertDoesNotThrow(() -> UUID.fromString(newRecord.getCorrelationId()));
        assertEquals("sn-new-004", newRecord.getSnSysId());
        assertEquals("INC0006002", newRecord.getSnNumber());
        assertEquals(Urgency.LOW, newRecord.getCurrentUrgency());
        assertTrue(newRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(newRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(statusUrl)));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(equalToJson("""
                        {
                          "short_description": "CPU_HIGH on web-01",
                          "description": "CPU usage exceeded 95%% for 5m",
                          "cmdb_ci": "web-01",
                          "impact": "1",
                          "urgency": "3",
                          "assignment_group": "Platform Ops",
                          "correlation_id": "%s"
                        }
                        """.formatted(newRecord.getCorrelationId()), false, false)));
    }

    private IncidentRecord saveActiveIncident(String sysId, String number, String correlationId, Urgency urgency) {
        IncidentRecord record = new IncidentRecord(FINGERPRINT, correlationId, urgency);
        record.setSnSysId(sysId);
        record.setSnNumber(number);
        return incidentRecordRepository.saveAndFlush(record);
    }
}
