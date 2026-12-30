package io.github.sashin123.incident.servicenow;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.github.sashin123.incident.dedupe.IncidentState;
import io.github.sashin123.incident.routing.Impact;
import io.github.sashin123.incident.routing.Urgency;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RetryingServiceNowClientTest {

    private static final String CORRELATION_ID = "web-01:cpu_high";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true))
            .build();

    private List<Duration> delays;
    private RetryingServiceNowClient client;

    @BeforeEach
    void setUp() {
        delays = new ArrayList<>();
        client = buildClient(Duration.ofSeconds(2));
    }

    private RetryingServiceNowClient buildClient(Duration readTimeout) {
        RestClient restClient = ServiceNowRestClientFactory.create(
                wireMock.baseUrl(),
                "user",
                "pass",
                Duration.ofSeconds(2),
                readTimeout
        );
        RetryPolicy retryPolicy = new RetryPolicy(4, Duration.ofSeconds(1), () -> 0.5);
        return new RetryingServiceNowClient(new RestServiceNowClient(restClient), retryPolicy, delays::add);
    }

    private static CreateIncidentRequest sampleRequest() {
        return new CreateIncidentRequest(
                "CPU high on web-01",
                "CPU usage exceeded 95% for 5m",
                "web-01",
                Impact.MEDIUM,
                Urgency.HIGH,
                "Platform Ops",
                CORRELATION_ID
        );
    }

    private static void stubCorrelationLookup(String jsonBody) {
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=" + CORRELATION_ID))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .willReturn(okJson(jsonBody)));
    }

    private static void verifyCorrelationLookupCount(int expectedCount) {
        wireMock.verify(expectedCount, getRequestedFor(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=" + CORRELATION_ID))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number")));
    }

    @Test
    void createIncidentRetriesOn429UsingRetryAfterWithoutCorrelationLookup() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-retry-after")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse()
                        .withStatus(429)
                        .withHeader(HttpHeaders.RETRY_AFTER, "5"))
                .willSetStateTo("after-429"));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-retry-after")
                .whenScenarioStateIs("after-429")
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sys-1",
                            "number": "INC0001"
                          }
                        }
                        """)));

        // when
        CreatedIncident actual = client.createIncident(sampleRequest());

        // then
        assertEquals(new CreatedIncident("sys-1", "INC0001"), actual);
        assertEquals(List.of(Duration.ofSeconds(5)), delays);
        wireMock.verify(2, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/api/now/table/incident")));
    }

    @Test
    void createIncidentFallsBackToBaseDelayWhenRetryAfterIsNonNumeric() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-non-numeric")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse()
                        .withStatus(429)
                        .withHeader(HttpHeaders.RETRY_AFTER, "Wed, 21 Oct 2026 07:28:00 GMT"))
                .willSetStateTo("after-429"));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-non-numeric")
                .whenScenarioStateIs("after-429")
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sys-1",
                            "number": "INC0001"
                          }
                        }
                        """)));

        // when
        CreatedIncident actual = client.createIncident(sampleRequest());

        // then
        assertEquals(new CreatedIncident("sys-1", "INC0001"), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, postRequestedFor(urlEqualTo("/api/now/table/incident")));
    }

    @Test
    void createIncidentFallsBackToBaseDelayWhenRetryAfterIsBlank() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-blank")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse()
                        .withStatus(429)
                        .withHeader(HttpHeaders.RETRY_AFTER, "   "))
                .willSetStateTo("after-429"));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-blank")
                .whenScenarioStateIs("after-429")
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sys-1",
                            "number": "INC0001"
                          }
                        }
                        """)));

        // when
        CreatedIncident actual = client.createIncident(sampleRequest());

        // then
        assertEquals(new CreatedIncident("sys-1", "INC0001"), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, postRequestedFor(urlEqualTo("/api/now/table/incident")));
    }

    @Test
    void createIncidentFallsBackToBaseDelayWhenRetryAfterIsMissing() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-missing")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("429-missing")
                .whenScenarioStateIs("after-429")
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sys-1",
                            "number": "INC0001"
                          }
                        }
                        """)));

        // when
        CreatedIncident actual = client.createIncident(sampleRequest());

        // then
        assertEquals(new CreatedIncident("sys-1", "INC0001"), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, postRequestedFor(urlEqualTo("/api/now/table/incident")));
    }

    @Test
    void createIncidentReturnsExistingIncidentAfter500WhenCorrelationLookupMatches() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(aResponse().withStatus(500)));
        stubCorrelationLookup("""
                {
                  "result": [
                    {
                      "sys_id": "existing-1",
                      "number": "INC0009"
                    }
                  ]
                }
                """);

        // when
        CreatedIncident actual = client.createIncident(sampleRequest());

        // then
        assertEquals(new CreatedIncident("existing-1", "INC0009"), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        verifyCorrelationLookupCount(1);
    }

    @Test
    void createIncidentRetriesPostAfter500WhenCorrelationLookupReturnsEmpty() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("500-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(500))
                .willSetStateTo("after-500"));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .inScenario("500-then-200")
                .whenScenarioStateIs("after-500")
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "sys-2",
                            "number": "INC0002"
                          }
                        }
                        """)));
        stubCorrelationLookup("""
                {
                  "result": []
                }
                """);

        // when
        CreatedIncident actual = client.createIncident(sampleRequest());

        // then
        assertEquals(new CreatedIncident("sys-2", "INC0002"), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        verifyCorrelationLookupCount(1);
    }

    @Test
    void createIncidentReturnsExistingIncidentAfterReadTimeoutWhenCorrelationLookupMatches() {
        // given
        RetryingServiceNowClient timeoutClient = buildClient(Duration.ofMillis(100));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(okJson("""
                        {
                          "result": {
                            "sys_id": "slow-1",
                            "number": "INC0010"
                          }
                        }
                        """).withFixedDelay(400)));
        stubCorrelationLookup("""
                {
                  "result": [
                    {
                      "sys_id": "existing-2",
                      "number": "INC0010"
                    }
                  ]
                }
                """);

        // when
        CreatedIncident actual = timeoutClient.createIncident(sampleRequest());

        // then
        assertEquals(new CreatedIncident("existing-2", "INC0010"), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        verifyCorrelationLookupCount(1);
    }

    @Test
    void createIncidentThrowsUnavailableExceptionAfterPersistent503() {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(aResponse().withStatus(503)));
        stubCorrelationLookup("""
                {
                  "result": []
                }
                """);

        // when
        ServiceNowUnavailableException thrown = assertThrows(
                ServiceNowUnavailableException.class,
                () -> client.createIncident(sampleRequest())
        );

        // then
        assertEquals("Failed with 503", thrown.getMessage());
        assertInstanceOf(RestClientResponseException.class, thrown.getCause());
        assertEquals(
                List.of(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4)),
                delays
        );
        wireMock.verify(4, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        verifyCorrelationLookupCount(3);
    }

    @Test
    void createIncidentThrowsUnavailableExceptionAfterPersistentTimeout() {
        // given
        RetryingServiceNowClient timeoutClient = buildClient(Duration.ofMillis(100));
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(ok().withFixedDelay(400)));
        stubCorrelationLookup("""
                {
                  "result": []
                }
                """);

        // when
        ServiceNowUnavailableException thrown = assertThrows(
                ServiceNowUnavailableException.class,
                () -> timeoutClient.createIncident(sampleRequest())
        );

        // then
        assertEquals("Timed out", thrown.getMessage());
        assertInstanceOf(ResourceAccessException.class, thrown.getCause());
        assertEquals(
                List.of(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4)),
                delays
        );
        wireMock.verify(4, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        verifyCorrelationLookupCount(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403})
    void createIncidentThrowsImmediatelyOnNonRetryableClientError(int statusCode) {
        // given
        wireMock.stubFor(post(urlEqualTo("/api/now/table/incident"))
                .willReturn(aResponse().withStatus(statusCode)));

        // when
        RestClientResponseException thrown = assertThrows(
                RestClientResponseException.class,
                () -> client.createIncident(sampleRequest())
        );

        // then
        assertEquals(statusCode, thrown.getStatusCode().value());
        assertEquals(List.of(), delays);
        wireMock.verify(1, postRequestedFor(urlEqualTo("/api/now/table/incident")));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/api/now/table/incident")));
    }

    @Test
    void getIncidentStatusRetriesOn503ThenReturnsStatus() {
        // given
        String url = "/api/now/table/incident/sys-123?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(url))
                .inScenario("status-503-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("after-503"));
        wireMock.stubFor(get(urlEqualTo(url))
                .inScenario("status-503-then-200")
                .whenScenarioStateIs("after-503")
                .willReturn(okJson("""
                        {
                          "result": {
                            "state": "2",
                            "resolved_at": ""
                          }
                        }
                        """)));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("sys-123");

        // then
        assertEquals(Optional.of(new IncidentStatus(IncidentState.OPEN, null)), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, getRequestedFor(urlEqualTo(url)));
    }

    @Test
    void getIncidentStatusReturnsEmptyOn404WithoutRetrying() {
        // given
        String url = "/api/now/table/incident/missing?sysparm_fields=state,resolved_at";
        wireMock.stubFor(get(urlEqualTo(url))
                .willReturn(notFound()));

        // when
        Optional<IncidentStatus> actual = client.getIncidentStatus("missing");

        // then
        assertEquals(Optional.empty(), actual);
        assertEquals(List.of(), delays);
        wireMock.verify(1, getRequestedFor(urlEqualTo(url)));
    }

    @Test
    void findByCorrelationIdRetriesOn500ThenReturnsIncident() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=" + CORRELATION_ID))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .inScenario("find-500-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(500))
                .willSetStateTo("after-500"));
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/incident"))
                .withQueryParam("sysparm_query", equalTo("correlation_id=" + CORRELATION_ID))
                .withQueryParam("sysparm_fields", equalTo("sys_id,number"))
                .inScenario("find-500-then-200")
                .whenScenarioStateIs("after-500")
                .willReturn(okJson("""
                        {
                          "result": [
                            {
                              "sys_id": "sys-7",
                              "number": "INC0007"
                            }
                          ]
                        }
                        """)));

        // when
        Optional<CreatedIncident> actual = client.findByCorrelationId(CORRELATION_ID);

        // then
        assertEquals(Optional.of(new CreatedIncident("sys-7", "INC0007")), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        verifyCorrelationLookupCount(2);
    }

    @Test
    void raiseUrgencyRetriesOnceOn429() {
        // given
        String url = "/api/now/table/incident/sys-123";
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("urgency-429-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("urgency-429-then-200")
                .whenScenarioStateIs("after-429")
                .willReturn(ok()));

        // when
        client.raiseUrgency("sys-123", Urgency.HIGH);

        // then
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, patchRequestedFor(urlEqualTo(url)));
    }

    @Test
    void reopenRetriesOnceOn429() {
        // given
        String url = "/api/now/table/incident/sys-123";
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("reopen-429-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("reopen-429-then-200")
                .whenScenarioStateIs("after-429")
                .willReturn(ok()));

        // when
        client.reopen("sys-123", Urgency.HIGH);

        // then
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, patchRequestedFor(urlEqualTo(url)));
    }

    @Test
    void setParentRetriesOnceOn429() {
        // given
        String url = "/api/now/table/incident/child-1";
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("parent-429-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("parent-429-then-200")
                .whenScenarioStateIs("after-429")
                .willReturn(ok()));

        // when
        client.setParent("child-1", "parent-2");

        // then
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, patchRequestedFor(urlEqualTo(url)));
    }

    @Test
    void createProblemRetriesOn429ThenReturnsCreatedProblem() {
        // given
        String url = "/api/now/table/problem";
        wireMock.stubFor(post(urlEqualTo(url))
                .inScenario("create-problem-429-then-201")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(post(urlEqualTo(url))
                .inScenario("create-problem-429-then-201")
                .whenScenarioStateIs("after-429")
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "result": {
                                    "sys_id": "prb-1",
                                    "number": "PRB0001"
                                  }
                                }
                                """)));
        CreateProblemRequest request = new CreateProblemRequest("Recurring CPU high", "web-01", "Platform Ops");

        // when
        CreatedProblem actual = client.createProblem(request);

        // then
        assertEquals(new CreatedProblem("prb-1", "PRB0001"), actual);
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, postRequestedFor(urlEqualTo(url)));
    }

    @Test
    void linkIncidentToProblemRetriesOnceOn429() {
        // given
        String url = "/api/now/table/incident/inc-1";
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("link-problem-429-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("link-problem-429-then-200")
                .whenScenarioStateIs("after-429")
                .willReturn(ok()));

        // when
        client.linkIncidentToProblem("inc-1", "prb-1");

        // then
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, patchRequestedFor(urlEqualTo(url)));
    }

    @Test
    void findKbArticleSysIdRetriesOn429ThenReturnsSysId() {
        // given
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id"))
                .inScenario("find-kb-429-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(get(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id"))
                .inScenario("find-kb-429-then-200")
                .whenScenarioStateIs("after-429")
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
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, getRequestedFor(urlPathEqualTo("/api/now/table/kb_knowledge"))
                .withQueryParam("sysparm_query", equalTo("number=KB0010042"))
                .withQueryParam("sysparm_fields", equalTo("sys_id")));
    }

    @Test
    void attachKnowledgeRetriesOnceOn429() {
        // given
        String url = "/api/now/table/m2m_kb_task";
        wireMock.stubFor(post(urlEqualTo(url))
                .inScenario("attach-kb-429-then-201")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(post(urlEqualTo(url))
                .inScenario("attach-kb-429-then-201")
                .whenScenarioStateIs("after-429")
                .willReturn(aResponse().withStatus(201)));

        // when
        client.attachKnowledge("task-1", "kb-sys-42");

        // then
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, postRequestedFor(urlEqualTo(url)));
    }

    @Test
    void addProblemWorkNoteRetriesOnceOn429() {
        // given
        String url = "/api/now/table/problem/prb-1";
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("work-note-429-then-200")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429))
                .willSetStateTo("after-429"));
        wireMock.stubFor(patch(urlEqualTo(url))
                .inScenario("work-note-429-then-200")
                .whenScenarioStateIs("after-429")
                .willReturn(ok()));

        // when
        client.addProblemWorkNote("prb-1", "Recurred again");

        // then
        assertEquals(List.of(Duration.ofSeconds(1)), delays);
        wireMock.verify(2, patchRequestedFor(urlEqualTo(url)));
    }
}
