package io.github.sashin123.incident.servicenow;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.sashin123.incident.dedupe.IncidentState;
import io.github.sashin123.incident.routing.Impact;
import io.github.sashin123.incident.routing.Urgency;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestServiceNowClientTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true))
            .build();

    private RestServiceNowClient client;
    private Logger clientLogger;
    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void setUp() {
        RestClient restClient = RestClient.builder()
                .baseUrl(wireMock.baseUrl())
                .build();
        client = new RestServiceNowClient(restClient);

        clientLogger = (Logger) LoggerFactory.getLogger(RestServiceNowClient.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        clientLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        clientLogger.detachAppender(logAppender);
        logAppender.stop();
    }

    private List<ILoggingEvent> warnEvents() {
        return logAppender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .toList();
    }

    @Test
    void createIncidentPostsExpectedJsonWithoutPriorityAndReturnsCreatedIncident() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "abc123",
                            "number": "INC0001234"
                          }
                        }
                        """)));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.MEDIUM,
                Urgency.HIGH,
                "Platform Ops",
                "web-01:cpu_high"
        );

        // when
        CreatedIncident actual = client.createIncident(request);

        // then
        assertEquals(new CreatedIncident("abc123", "INC0001234"), actual);
        wireMock.verify(postRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withRequestBody(equalToJson("""
                        {
                          "short_description": "CPU high on web-01",
                          "description": "CPU usage exceeded 95% for 5m",
                          "cmdb_ci": "web-01",
                          "impact": "2",
                          "urgency": "1",
                          "assignment_group": "Platform Ops",
                          "correlation_id": "web-01:cpu_high"
                        }
                        """, false, false)));
    }

    @Test
    void createIncidentDoesNotWarnWhenEchoedFieldsMatchRequest() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "abc123",
                            "number": "INC0001234",
                            "assignment_group": "Platform Ops",
                            "impact": "2",
                            "urgency": "1"
                          }
                        }
                        """)));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.MEDIUM,
                Urgency.HIGH,
                "Platform Ops",
                "web-01:cpu_high"
        );

        // when
        CreatedIncident actual = client.createIncident(request);

        // then
        assertEquals(new CreatedIncident("abc123", "INC0001234"), actual);
        assertEquals(List.of(), warnEvents());
    }

    @Test
    void createIncidentWarnsWhenAssignmentGroupIsSilentlyDropped() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "abc123",
                            "number": "INC0001234",
                            "assignment_group": "",
                            "impact": "2",
                            "urgency": "1"
                          }
                        }
                        """)));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.MEDIUM,
                Urgency.HIGH,
                "Platform Ops",
                "web-01:cpu_high"
        );

        // when
        CreatedIncident actual = client.createIncident(request);

        // then
        assertEquals(new CreatedIncident("abc123", "INC0001234"), actual);
        List<ILoggingEvent> warnings = warnEvents();
        assertEquals(1, warnings.size());
        assertEquals(
                "ServiceNow incident INC0001234 returned assignment_group= instead of Platform Ops (possible field-level write ACL)",
                warnings.getFirst().getFormattedMessage()
        );
    }

    @Test
    void createIncidentWarnsWhenImpactIsOmitted() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "abc123",
                            "number": "INC0001234",
                            "assignment_group": "Platform Ops",
                            "impact": null,
                            "urgency": "1"
                          }
                        }
                        """)));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.HIGH,
                Urgency.HIGH,
                "Platform Ops",
                "web-01:cpu_high"
        );

        // when
        CreatedIncident actual = client.createIncident(request);

        // then
        assertEquals(new CreatedIncident("abc123", "INC0001234"), actual);
        List<ILoggingEvent> warnings = warnEvents();
        assertEquals(1, warnings.size());
        assertEquals(
                "ServiceNow incident INC0001234 returned impact=null instead of 1 (possible field-level write ACL)",
                warnings.getFirst().getFormattedMessage()
        );
    }

    @Test
    void createIncidentWarnsWhenUrgencyIsOverwritten() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "abc123",
                            "number": "INC0001234",
                            "assignment_group": "Platform Ops",
                            "impact": "1",
                            "urgency": "3"
                          }
                        }
                        """)));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.HIGH,
                Urgency.HIGH,
                "Platform Ops",
                "web-01:cpu_high"
        );

        // when
        CreatedIncident actual = client.createIncident(request);

        // then
        assertEquals(new CreatedIncident("abc123", "INC0001234"), actual);
        List<ILoggingEvent> warnings = warnEvents();
        assertEquals(1, warnings.size());
        assertEquals(
                "ServiceNow incident INC0001234 returned urgency=3 instead of 1 (possible field-level write ACL)",
                warnings.getFirst().getFormattedMessage()
        );
    }

    @Test
    void createIncidentDoesNotWarnWhenAssignmentGroupInRequestIsNull() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "abc123",
                            "number": "INC0001234",
                            "assignment_group": "",
                            "impact": "1",
                            "urgency": "1"
                          }
                        }
                        """)));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.HIGH,
                Urgency.HIGH,
                null,
                "web-01:cpu_high"
        );

        // when
        CreatedIncident actual = client.createIncident(request);

        // then
        assertEquals(new CreatedIncident("abc123", "INC0001234"), actual);
        assertEquals(List.of(), warnEvents());
    }

    @Test
    void createIncidentThrowsWhenResultIsMissing() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("{}")));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.HIGH,
                Urgency.HIGH,
                "Platform Ops",
                "web-01:cpu_high"
        );

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.createIncident(request)
        );

        // then
        assertEquals("ServiceNow createIncident returned an empty response", thrown.getMessage());
    }

    @Test
    void createIncidentThrowsWhenResponseBodyIsEmpty() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("")));
        CreateIncidentRequest request = new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.HIGH,
                Urgency.HIGH,
                "Platform Ops",
                "web-01:cpu_high"
        );

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.createIncident(request)
        );

        // then
        assertEquals("ServiceNow createIncident returned an empty response", thrown.getMessage());
    }

    @Test
    void getIncidentStatusRequestsExactPathAndFieldsQueryParam() {
        // given
        String expectedUrl = "/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(expectedUrl))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "1",
                            "resolved_at": ""
                          }
                        }
                        """)));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("sys-123");

        // then
        assertEquals(Optional.of(new IncidentStatus(IncidentState.OPEN, null)), actual);
        wireMock.verify(getRequestedFor(urlEqualTo(expectedUrl)));
    }

    @ParameterizedTest
    @CsvSource({
            "1, OPEN",
            "2, OPEN",
            "3, OPEN",
            "6, RESOLVED",
            "7, CLOSED",
            "8, CLOSED"
    })
    void getIncidentStatusMapsServiceNowStateCodes(String snState, IncidentState expectedState) {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "%s",
                            "resolved_at": ""
                          }
                        }
                        """.formatted(snState))));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("sys-123");

        // then
        assertEquals(Optional.of(new IncidentStatus(expectedState, null)), actual);
    }

    @Test
    void getIncidentStatusParsesResolvedAtAsUtcInstant() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "6",
                            "resolved_at": "2026-12-28 18:00:00"
                          }
                        }
                        """)));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("sys-123");

        // then
        assertEquals(
                Optional.of(new IncidentStatus(IncidentState.RESOLVED, Instant.parse("2026-12-28T18:00:00Z"))),
                actual
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void getIncidentStatusReturnsNullResolvedAtWhenBlank(String resolvedAt) {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "2",
                            "resolved_at": "%s"
                          }
                        }
                        """.formatted(resolvedAt))));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("sys-123");

        // then
        assertEquals(Optional.of(new IncidentStatus(IncidentState.OPEN, null)), actual);
    }

    @Test
    void getIncidentStatusReturnsNullResolvedAtWhenFieldIsMissing() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "2"
                          }
                        }
                        """)));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("sys-123");

        // then
        assertEquals(Optional.of(new IncidentStatus(IncidentState.OPEN, null)), actual);
    }

    @Test
    void getIncidentStatusReturnsNullResolvedAtWhenFieldIsNull() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "2",
                            "resolved_at": null
                          }
                        }
                        """)));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("sys-123");

        // then
        assertEquals(Optional.of(new IncidentStatus(IncidentState.OPEN, null)), actual);
    }

    @Test
    void getIncidentStatusReturnsEmptyOnNotFound() {
        // given
        String expectedUrl = "/api/now/table/incident/missing-id?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(expectedUrl))
                .willReturn(notFound()));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("missing-id");

        // then
        assertEquals(Optional.empty(), actual);
        wireMock.verify(getRequestedFor(urlEqualTo(expectedUrl)));
    }

    @Test
    void getIncidentStatusThrowsWhenResultIsMissing() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("{}")));

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.getIncidentStatus("sys-123")
        );

        // then
        assertEquals("ServiceNow getIncidentStatus returned an empty response for sysId: sys-123", thrown.getMessage());
    }

    @Test
    void getIncidentStatusThrowsWhenResponseBodyIsEmpty() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("")));

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.getIncidentStatus("sys-123")
        );

        // then
        assertEquals("ServiceNow getIncidentStatus returned an empty response for sysId: sys-123", thrown.getMessage());
    }

    @Test
    void getIncidentStatusThrowsWhenStateIsMissing() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "resolved_at": ""
                          }
                        }
                        """)));

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.getIncidentStatus("sys-123")
        );

        // then
        assertEquals("ServiceNow incident state is missing", thrown.getMessage());
    }

    @Test
    void getIncidentStatusThrowsWhenStateIsUnknown() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "99",
                            "resolved_at": ""
                          }
                        }
                        """)));

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.getIncidentStatus("sys-123")
        );

        // then
        assertTrue(thrown.getMessage().contains("99"));
    }

    @Test
    void raiseUrgencyPatchesUrgencyAsString() {
        // given
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/sys-123"))
                .willReturn(ok()));

        // when
        client.raiseUrgency("sys-123", Urgency.HIGH);

        // then
        wireMock.verify(patchRequestedFor(urlEqualTo("/api/now/table/incident/sys-123"))
                .withRequestBody(equalToJson("""
                        {
                          "urgency": "1"
                        }
                        """, false, false)));
    }

    @Test
    void reopenWithNewUrgencyPatchesStateAndUrgencyAsStrings() {
        // given
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/sys-123"))
                .willReturn(ok()));

        // when
        client.reopen("sys-123", Urgency.HIGH);

        // then
        wireMock.verify(patchRequestedFor(urlEqualTo("/api/now/table/incident/sys-123"))
                .withRequestBody(equalToJson("""
                        {
                          "state": "2",
                          "urgency": "1"
                        }
                        """, false, false)));
    }

    @Test
    void reopenWithoutNewUrgencyPatchesOnlyState() {
        // given
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/sys-123"))
                .willReturn(ok()));

        // when
        client.reopen("sys-123", null);

        // then
        wireMock.verify(patchRequestedFor(urlEqualTo("/api/now/table/incident/sys-123"))
                .withRequestBody(equalToJson("""
                        {
                          "state": "2"
                        }
                        """, false, false)));
    }

    @Test
    void setParentPatchesParentIncidentOnChild() {
        // given
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/child-123"))
                .willReturn(ok()));

        // when
        client.setParent("child-123", "parent-456");

        // then
        wireMock.verify(patchRequestedFor(urlEqualTo("/api/now/table/incident/child-123"))
                .withRequestBody(equalToJson("""
                        {
                          "parent_incident": "parent-456"
                        }
                        """, false, false)));
    }

    @Test
    void findByCorrelationIdRequestsExpectedQueryAndReturnsFirstMatchingIncident() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-123"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .willReturn(okJson("""
                        {
                          "result": [
                            {
                              "sys_id": "abc123",
                              "number": "INC0001234"
                            }
                          ]
                        }
                        """)));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId("corr-123");

        // then
        assertEquals(Optional.of(new CreatedIncident("abc123", "INC0001234")), actual);
        wireMock.verify(getRequestedFor(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-123"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number")));
    }

    @Test
    void findByCorrelationIdReturnsEmptyWhenResultIsEmptyArray() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-123"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .willReturn(okJson("""
                        {
                          "result": []
                        }
                        """)));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId("corr-123");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findByCorrelationIdReturnsEmptyWhenResultIsMissing() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-123"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .willReturn(okJson("{}")));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId("corr-123");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findByCorrelationIdReturnsEmptyWhenResponseBodyIsEmpty() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=corr-123"))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("")));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId("corr-123");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void createProblemPostsExpectedJsonAndReturnsCreatedProblem() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/problem"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "prb-123",
                            "number": "PRB0001234"
                          }
                        }
                        """)));
        CreateProblemRequest request = new CreateProblemRequest(
                "Recurring CPU high on web-01",
                "web-01",
                "Platform Ops"
        );

        // when
        CreatedProblem actual = client.createProblem(request);

        // then
        assertEquals(new CreatedProblem("prb-123", "PRB0001234"), actual);
        wireMock.verify(postRequestedFor(urlEqualTo("/api/now/table/problem"))
                .withRequestBody(equalToJson("""
                        {
                          "short_description": "Recurring CPU high on web-01",
                          "cmdb_ci": "web-01",
                          "assignment_group": "Platform Ops"
                        }
                        """, false, false)));
    }

    @Test
    void createProblemThrowsWhenResultIsMissing() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/problem"))
                .willReturn(okJson("{}")));
        CreateProblemRequest request = new CreateProblemRequest(
                "Recurring CPU high on web-01",
                "web-01",
                "Platform Ops"
        );

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.createProblem(request)
        );

        // then
        assertEquals("ServiceNow createProblem returned an empty response", thrown.getMessage());
    }

    @Test
    void createProblemThrowsWhenResponseBodyIsEmpty() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/problem"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("")));
        CreateProblemRequest request = new CreateProblemRequest(
                "Recurring CPU high on web-01",
                "web-01",
                "Platform Ops"
        );

        // when
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> client.createProblem(request)
        );

        // then
        assertEquals("ServiceNow createProblem returned an empty response", thrown.getMessage());
    }

    @Test
    void linkIncidentToProblemPatchesProblemIdOnIncident() {
        // given
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/incident/inc-123"))
                .willReturn(ok()));

        // when
        client.linkIncidentToProblem("inc-123", "prb-456");

        // then
        wireMock.verify(patchRequestedFor(urlEqualTo("/api/now/table/incident/inc-123"))
                .withRequestBody(equalToJson("""
                        {
                          "problem_id": "prb-456"
                        }
                        """, false, false)));
    }

    @Test
    void findKbArticleSysIdRequestsExpectedQueryAndReturnsSysId() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id"))
                .willReturn(okJson("""
                        {
                          "result": [
                            {
                              "sys_id": "kb-sys-42"
                            }
                          ]
                        }
                        """)));

        // when
        Optional<String> actual = client.findKbArticleSysId("KB0010042");

        // then
        assertEquals(Optional.of("kb-sys-42"), actual);
        wireMock.verify(getRequestedFor(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id")));
    }

    @Test
    void findKbArticleSysIdReturnsEmptyWhenResultIsEmptyArray() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id"))
                .willReturn(okJson("""
                        {
                          "result": []
                        }
                        """)));

        // when
        Optional<String> actual = client.findKbArticleSysId("KB0010042");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findKbArticleSysIdReturnsEmptyWhenResultIsNull() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id"))
                .willReturn(okJson("""
                        {
                          "result": null
                        }
                        """)));

        // when
        Optional<String> actual = client.findKbArticleSysId("KB0010042");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findKbArticleSysIdReturnsEmptyWhenResponseBodyIsEmpty() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("")));

        // when
        Optional<String> actual = client.findKbArticleSysId("KB0010042");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void findKbArticleSysIdReturnsEmptyWhenSysIdIsNull() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id"))
                .willReturn(okJson("""
                        {
                          "result": [
                            {
                              "sys_id": null
                            }
                          ]
                        }
                        """)));

        // when
        Optional<String> actual = client.findKbArticleSysId("KB0010042");

        // then
        assertEquals(Optional.empty(), actual);
    }

    @Test
    void attachKnowledgePostsExpectedJsonToM2mKbTaskTable() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/m2m_kb_task"))
                .willReturn(aResponse().withStatus(201)));

        // when
        client.attachKnowledge("task-123", "kb-sys-42");

        // then
        wireMock.verify(postRequestedFor(urlEqualTo("/api/now/table/m2m_kb_task"))
                .withRequestBody(equalToJson("""
                        {
                          "kb_knowledge": "kb-sys-42",
                          "task": "task-123"
                        }
                        """, false, false)));
    }

    @Test
    void addProblemWorkNotePatchesWorkNotesFieldOnProblem() {
        // given
        wireMock.stubFor(patch(urlEqualTo("/api/now/table/problem/prb-456"))
                .willReturn(ok()));

        // when
        client.addProblemWorkNote("prb-456", "Recurred on web-01 (INC0001234)");

        // then
        wireMock.verify(patchRequestedFor(urlEqualTo("/api/now/table/problem/prb-456"))
                .withRequestBody(equalToJson("""
                        {
                          "work_notes": "Recurred on web-01 (INC0001234)"
                        }
                        """, false, false)));
    }
}
