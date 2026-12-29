package io.github.sashin123.incident.servicenow;

import com.github.tomakehurst.wiremock.client.BasicCredentials;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ServiceNowRestClientFactoryTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().http2PlainDisabled(true))
            .build();

    @Test
    void createSendsBasicAuthHeaderWhenUsernameAndPasswordProvided() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident"))
                .willReturn(ok()));
        RestClient restClient = ServiceNowRestClientFactory.create(
                wireMock.baseUrl(),
                "admin",
                "secret",
                Duration.ofSeconds(1),
                Duration.ofSeconds(1)
        );

        // when
        ResponseEntity<Void> response = restClient.get()
                .uri("/api/now/table/incident")
                .retrieve()
                .toBodilessEntity();

        // then
        assertEquals(HttpStatus.OK, response.getStatusCode());
        wireMock.verify(1, getRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withBasicAuth(new BasicCredentials("admin", "secret")));
    }

    @Test
    void createOmitsAuthorizationHeaderWhenUsernameIsNull() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident"))
                .willReturn(ok()));
        RestClient restClient = ServiceNowRestClientFactory.create(
                wireMock.baseUrl(),
                null,
                "secret",
                Duration.ofSeconds(1),
                Duration.ofSeconds(1)
        );

        // when
        ResponseEntity<Void> response = restClient.get()
                .uri("/api/now/table/incident")
                .retrieve()
                .toBodilessEntity();

        // then
        assertEquals(HttpStatus.OK, response.getStatusCode());
        wireMock.verify(1, getRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withHeader("Authorization", absent()));
    }

    @Test
    void createOmitsAuthorizationHeaderWhenPasswordIsNull() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident"))
                .willReturn(ok()));
        RestClient restClient = ServiceNowRestClientFactory.create(
                wireMock.baseUrl(),
                "admin",
                null,
                Duration.ofSeconds(1),
                Duration.ofSeconds(1)
        );

        // when
        ResponseEntity<Void> response = restClient.get()
                .uri("/api/now/table/incident")
                .retrieve()
                .toBodilessEntity();

        // then
        assertEquals(HttpStatus.OK, response.getStatusCode());
        wireMock.verify(1, getRequestedFor(urlEqualTo("/api/now/table/incident"))
                .withHeader("Authorization", absent()));
    }

    @Test
    void createThrowsResourceAccessExceptionWhenReadTimeoutExceeded() {
        // given
        wireMock.stubFor(get(urlEqualTo("/api/now/table/incident"))
                .willReturn(ok().withFixedDelay(400)));
        RestClient restClient = ServiceNowRestClientFactory.create(
                wireMock.baseUrl(),
                "admin",
                "secret",
                Duration.ofSeconds(1),
                Duration.ofMillis(100)
        );

        // when / then
        assertThrows(
                ResourceAccessException.class,
                () -> restClient.get()
                        .uri("/api/now/table/incident")
                        .retrieve()
                        .toBodilessEntity()
        );
    }
}
