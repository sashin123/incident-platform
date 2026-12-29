package io.github.sashin123.incident.dedupe;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertOutcome;
import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.alert.AlertStatus;
import io.github.sashin123.incident.alert.Severity;
import io.github.sashin123.incident.grouping.ConfigDependencyLookup;
import io.github.sashin123.incident.grouping.GroupingService;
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
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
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
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    private static final String PARENT_HOST = "db-prod-01";
    private static final String CHILD_HOST = "app-prod-01";
    private static final String OTHER_CHILD_HOST = "app-prod-02";
    private static final String PARENT_ALERT_TYPE = "DB_DOWN";
    private static final String CHILD_ALERT_TYPE = "HTTP_500";
    private static final String PARENT_FINGERPRINT = PARENT_HOST + ":" + PARENT_ALERT_TYPE;
    private static final String CHILD_FINGERPRINT = CHILD_HOST + ":" + CHILD_ALERT_TYPE;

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
                Clock.fixed(NOW, ZoneOffset.UTC),
                new ConfigDependencyLookup(Map.of(CHILD_HOST, PARENT_HOST, OTHER_CHILD_HOST, PARENT_HOST)),
                new GroupingService(Duration.ofMinutes(15))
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

    @Test
    void processChildAlertWhenParentHasOpenIncidentGroupsUnderParentWithoutCreatingIncident() {
        // given
        IncidentRecord parent = saveActiveIncident(PARENT_FINGERPRINT, "sn-parent-open-001", "INC0007001", "corr-parent-open-001", Urgency.HIGH);
        Alert alert = alertRepository.saveAndFlush(new Alert(CHILD_HOST, CHILD_ALERT_TYPE, "500 errors spiking", Severity.CRITICAL, NOW));
        String parentStatusUrl = "/api/now/table/incident/sn-parent-open-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(parentStatusUrl))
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
        assertEquals(AlertOutcome.GROUPED, outcome);
        assertTrue(incidentRecordRepository.findByFingerprintAndActiveTrue(CHILD_FINGERPRINT).isEmpty());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.GROUPED, savedAlert.getOutcome());
        assertEquals(parent.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(parentStatusUrl)));
        wireMock.verify(0, postRequestedFor(anyUrl()));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processChildAlertWhenParentIncidentIsResolvedCreatesStandaloneIncident() {
        // given
        saveActiveIncident(PARENT_FINGERPRINT, "sn-parent-res-001", "INC0007002", "corr-parent-res-001", Urgency.HIGH);
        Alert alert = alertRepository.saveAndFlush(new Alert(CHILD_HOST, CHILD_ALERT_TYPE, "500 errors spiking", Severity.MAJOR, NOW));
        String parentStatusUrl = "/api/now/table/incident/sn-parent-res-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(parentStatusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "6",
                            "resolved_at": "2026-12-29 11:30:00"
                          }
                        }
                        """)));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-child-standalone-001",
                            "number": "INC0007003"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord childRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(CHILD_FINGERPRINT).orElseThrow();
        assertEquals("sn-child-standalone-001", childRecord.getSnSysId());
        assertEquals("INC0007003", childRecord.getSnNumber());
        assertNull(childRecord.getParentIncidentRecordId());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(childRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(parentStatusUrl)));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(equalToJson("""
                        {
                          "short_description": "HTTP_500 on app-prod-01",
                          "description": "500 errors spiking",
                          "cmdb_ci": "app-prod-01",
                          "impact": "2",
                          "urgency": "2",
                          "assignment_group": "Service Desk",
                          "correlation_id": "%s"
                        }
                        """.formatted(childRecord.getCorrelationId()), false, false)));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processChildAlertWhenParentIncidentReturnsNotFoundCreatesStandaloneIncident() {
        // given
        saveActiveIncident(PARENT_FINGERPRINT, "sn-parent-404-001", "INC0007004", "corr-parent-404-001", Urgency.HIGH);
        Alert alert = alertRepository.saveAndFlush(new Alert(CHILD_HOST, CHILD_ALERT_TYPE, "500 errors spiking", Severity.MINOR, NOW));
        String parentStatusUrl = "/api/now/table/incident/sn-parent-404-001?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(parentStatusUrl))
                .willReturn(notFound()));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-child-standalone-002",
                            "number": "INC0007005"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord childRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(CHILD_FINGERPRINT).orElseThrow();
        assertEquals("sn-child-standalone-002", childRecord.getSnSysId());
        assertEquals("INC0007005", childRecord.getSnNumber());
        assertNull(childRecord.getParentIncidentRecordId());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(childRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(parentStatusUrl)));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processParentAlertReparentsRecentUnparentedChildIncident() {
        // given
        IncidentRecord child = saveActiveIncident(CHILD_FINGERPRINT, "sn-child-recent-001", "INC0008001", "corr-child-recent-001", Urgency.MEDIUM);
        updateCreatedAt(child.getId(), NOW.minus(Duration.ofMinutes(5)));
        Alert alert = alertRepository.saveAndFlush(new Alert(PARENT_HOST, PARENT_ALERT_TYPE, "Primary DB unreachable", Severity.CRITICAL, NOW));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-parent-new-001",
                            "number": "INC0008002"
                          }
                        }
                        """)));
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/sn-child-recent-001"))
                .willReturn(ok()));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord parentRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(PARENT_FINGERPRINT).orElseThrow();
        assertEquals("sn-parent-new-001", parentRecord.getSnSysId());
        assertNull(parentRecord.getParentIncidentRecordId());

        IncidentRecord reloadedChild = incidentRecordRepository.findById(child.getId()).orElseThrow();
        assertEquals(parentRecord.getId(), reloadedChild.getParentIncidentRecordId());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(parentRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(0, getRequestedFor(anyUrl()));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        wireMock.verify(1, patchRequestedFor(urlEqualTo("/api/now/table/incident/sn-child-recent-001"))
                .withRequestBody(equalToJson("""
                        {
                          "parent_incident": "sn-parent-new-001"
                        }
                        """, false, false)));
    }

    @Test
    void processParentAlertDoesNotReparentChildCreatedOutsideWindow() {
        // given
        IncidentRecord child = saveActiveIncident(CHILD_FINGERPRINT, "sn-child-old-001", "INC0008003", "corr-child-old-001", Urgency.MEDIUM);
        updateCreatedAt(child.getId(), NOW.minus(Duration.ofMinutes(15).plusSeconds(1)));
        Alert alert = alertRepository.saveAndFlush(new Alert(PARENT_HOST, PARENT_ALERT_TYPE, "Primary DB unreachable", Severity.CRITICAL, NOW));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-parent-new-002",
                            "number": "INC0008004"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord reloadedChild = incidentRecordRepository.findById(child.getId()).orElseThrow();
        assertNull(reloadedChild.getParentIncidentRecordId());

        wireMock.verify(0, getRequestedFor(anyUrl()));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processParentAlertDoesNotReparentChildThatAlreadyHasParent() {
        // given
        IncidentRecord existingParent = saveActiveIncident("other-parent:OUTAGE", "sn-other-parent-001", "INC0008005", "corr-other-parent-001", Urgency.HIGH);
        IncidentRecord child = new IncidentRecord(CHILD_FINGERPRINT, "corr-child-parented-001", Urgency.MEDIUM);
        child.setSnSysId("sn-child-parented-001");
        child.setSnNumber("INC0008006");
        child.setParentIncidentRecordId(existingParent.getId());
        child = incidentRecordRepository.saveAndFlush(child);
        updateCreatedAt(child.getId(), NOW.minus(Duration.ofMinutes(5)));

        Alert alert = alertRepository.saveAndFlush(new Alert(PARENT_HOST, PARENT_ALERT_TYPE, "Primary DB unreachable", Severity.CRITICAL, NOW));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-parent-new-003",
                            "number": "INC0008007"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord reloadedChild = incidentRecordRepository.findById(child.getId()).orElseThrow();
        assertEquals(existingParent.getId(), reloadedChild.getParentIncidentRecordId());

        wireMock.verify(0, getRequestedFor(anyUrl()));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processRepeatChildAlertWithOwnOpenIncidentMarksDuplicateInsteadOfGroupingUnderParent() {
        // given
        saveActiveIncident(PARENT_FINGERPRINT, "sn-parent-open-002", "INC0009001", "corr-parent-open-002", Urgency.HIGH);
        IncidentRecord child = saveActiveIncident(CHILD_FINGERPRINT, "sn-child-own-001", "INC0009002", "corr-child-own-001", Urgency.MEDIUM);
        Alert alert = alertRepository.saveAndFlush(new Alert(CHILD_HOST, CHILD_ALERT_TYPE, "500 errors spiking", Severity.MAJOR, NOW));
        String childStatusUrl = "/api/now/table/incident/sn-child-own-001?sysparm_fields=state,resolved_at";
        String parentStatusUrl = "/api/now/table/incident/sn-parent-open-002?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(childStatusUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "2",
                            "resolved_at": ""
                          }
                        }
                        """)));
        wireMock.stubFor(get(urlEqualTo(parentStatusUrl))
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
        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.DUPLICATE, savedAlert.getOutcome());
        assertEquals(child.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlEqualTo(childStatusUrl)));
        wireMock.verify(0, getRequestedFor(urlEqualTo(parentStatusUrl)));
        wireMock.verify(0, postRequestedFor(anyUrl()));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processWhenActiveIncidentHasNullSysIdAndCorrelationIdMatchesBackfillsAndMarksCreated() {
        // given
        IncidentRecord existing = saveActiveIncident(null, null, "corr-backfill-001", Urgency.MEDIUM);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.MAJOR, NOW));
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-backfill-001"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .willReturn(okJson("""
                        {
                          "result": [
                            {
                              "sys_id": "sn-backfilled-001",
                              "number": "INC0010001"
                            }
                          ]
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord reloadedRecord = incidentRecordRepository.findById(existing.getId()).orElseThrow();
        assertTrue(reloadedRecord.isActive());
        assertEquals("sn-backfilled-001", reloadedRecord.getSnSysId());
        assertEquals("INC0010001", reloadedRecord.getSnNumber());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(existing.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-backfill-001"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number")));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/api/now/table/incident/null")));
        wireMock.verify(0, postRequestedFor(anyUrl()));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processWhenActiveIncidentHasNullSysIdAndCorrelationIdMissingDeactivatesOldAndCreatesNew() {
        // given
        IncidentRecord existing = saveActiveIncident(null, null, "corr-empty-001", Urgency.LOW);
        Alert alert = alertRepository.saveAndFlush(new Alert(HOST, ALERT_TYPE, MESSAGE, Severity.CRITICAL, NOW));
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-empty-001"))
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
                            "sys_id": "sn-created-after-empty-001",
                            "number": "INC0010002"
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
        assertNull(oldRecord.getSnSysId());

        IncidentRecord newRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(FINGERPRINT).orElseThrow();
        assertNotEquals(existing.getId(), newRecord.getId());
        assertNotEquals("corr-empty-001", newRecord.getCorrelationId());
        assertDoesNotThrow(() -> UUID.fromString(newRecord.getCorrelationId()));
        assertEquals("sn-created-after-empty-001", newRecord.getSnSysId());
        assertEquals("INC0010002", newRecord.getSnNumber());
        assertEquals(Urgency.HIGH, newRecord.getCurrentUrgency());
        assertTrue(newRecord.isActive());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(newRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(1, getRequestedFor(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-empty-001"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number")));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/api/now/table/incident/null")));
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
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    @Test
    void processChildAlertWhenParentHasNullSysIdSkipsParentAndCreatesStandaloneIncident() {
        // given
        saveActiveIncident(PARENT_FINGERPRINT, null, null, "corr-parent-null-001", Urgency.HIGH);
        Alert alert = alertRepository.saveAndFlush(new Alert(CHILD_HOST, CHILD_ALERT_TYPE, "500 errors spiking", Severity.MAJOR, NOW));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sn-child-null-parent-001",
                            "number": "INC0010003"
                          }
                        }
                        """)));

        // when
        AlertOutcome outcome = processor.process(alert);
        entityManager.flush();
        entityManager.clear();

        // then
        assertEquals(AlertOutcome.CREATED, outcome);
        IncidentRecord childRecord = incidentRecordRepository.findByFingerprintAndActiveTrue(CHILD_FINGERPRINT).orElseThrow();
        assertEquals("sn-child-null-parent-001", childRecord.getSnSysId());
        assertEquals("INC0010003", childRecord.getSnNumber());
        assertNull(childRecord.getParentIncidentRecordId());

        Alert savedAlert = alertRepository.findById(alert.getId()).orElseThrow();
        assertEquals(AlertStatus.PROCESSED, savedAlert.getStatus());
        assertEquals(AlertOutcome.CREATED, savedAlert.getOutcome());
        assertEquals(childRecord.getId(), savedAlert.getIncidentRecordId());

        wireMock.verify(0, getRequestedFor(anyUrl()));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/api/now/table/incident/null")));
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        wireMock.verify(0, patchRequestedFor(anyUrl()));
    }

    private IncidentRecord saveActiveIncident(String sysId, String number, String correlationId, Urgency urgency) {
        return saveActiveIncident(FINGERPRINT, sysId, number, correlationId, urgency);
    }

    private IncidentRecord saveActiveIncident(String fingerprint, String sysId, String number, String correlationId, Urgency urgency) {
        IncidentRecord record = new IncidentRecord(fingerprint, correlationId, urgency);
        record.setSnSysId(sysId);
        record.setSnNumber(number);
        return incidentRecordRepository.saveAndFlush(record);
    }

    private void updateCreatedAt(Long incidentRecordId, Instant createdAt) {
        int updated = entityManager.createNativeQuery(
                        "UPDATE incident_record SET created_at = :createdAt WHERE id = :id")
                .setParameter("createdAt", createdAt)
                .setParameter("id", incidentRecordId)
                .executeUpdate();
        assertEquals(1, updated);
        entityManager.flush();
        entityManager.clear();
    }
}
