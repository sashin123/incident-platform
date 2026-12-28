package io.github.sashin123.incident.intake;

import io.github.sashin123.incident.alert.Alert;
import io.github.sashin123.incident.alert.AlertRepository;
import io.github.sashin123.incident.alert.AlertStatus;
import io.github.sashin123.incident.alert.Severity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.InvalidFormatException;

import java.time.Instant;
import java.util.Arrays;
import java.util.Map;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AlertIntakeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AlertRepository alertRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void postValidAlertReturnsAcceptedAndPersistsAlert() throws Exception {
        // given
        Instant firedAt = Instant.parse("2026-12-28T10:15:30Z");
        String body = """
                {
                  "host": "web-01",
                  "alertType": "CPU_HIGH",
                  "message": "CPU usage above 95%",
                  "severity": "CRITICAL",
                  "timestamp": "2026-12-28T10:15:30Z"
                }
                """;

        // when
        String responseJson = mockMvc.perform(post("/api/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse()
                .getContentAsString();

        // then
        AlertAccepted accepted = objectMapper.readValue(responseJson, AlertAccepted.class);
        assertNotNull(accepted.id());

        entityManager.flush();
        entityManager.clear();

        Alert saved = alertRepository.findById(accepted.id()).orElseThrow();
        assertEquals(new AlertAccepted(saved.getId(), AlertStatus.RECEIVED), accepted);
        assertEquals("web-01", saved.getHost());
        assertEquals("CPU_HIGH", saved.getAlertType());
        assertEquals("CPU usage above 95%", saved.getMessage());
        assertEquals(Severity.CRITICAL, saved.getSeverity());
        assertEquals(firedAt, saved.getFiredAt());
        assertEquals("web-01:CPU_HIGH", saved.getFingerprint());
        assertEquals(AlertStatus.RECEIVED, saved.getStatus());
        assertNotNull(saved.getReceivedAt());
        assertNull(saved.getOutcome());
        assertNull(saved.getIncidentRecordId());
    }

    @Test
    void postBlankHostReturnsBadRequestWithHostFieldError() throws Exception {
        // given
        String body = """
                {
                  "host": "   ",
                  "alertType": "CPU_HIGH",
                  "message": "CPU usage above 95%",
                  "severity": "MAJOR",
                  "timestamp": "2026-12-28T10:15:30Z"
                }
                """;

        // when / then
        mockMvc.perform(post("/api/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors.host").value("must not be blank"));
    }

    @Test
    void postMultipleBlankAndNullFieldsReturnsAllFieldErrors() throws Exception {
        // given
        String body = """
                {
                  "host": "",
                  "alertType": " ",
                  "message": ""
                }
                """;

        // when / then
        mockMvc.perform(post("/api/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.length()").value(5))
                .andExpect(jsonPath("$.errors.host").value("must not be blank"))
                .andExpect(jsonPath("$.errors.alertType").value("must not be blank"))
                .andExpect(jsonPath("$.errors.message").value("must not be blank"))
                .andExpect(jsonPath("$.errors.severity").value("must not be null"))
                .andExpect(jsonPath("$.errors.timestamp").value("must not be null"));
    }

    @Test
    void postUnknownSeverityReturnsBadRequestWithAllowedEnumValues() throws Exception {
        // given
        String body = """
                {
                  "host": "web-01",
                  "alertType": "CPU_HIGH",
                  "message": "CPU usage above 95%",
                  "severity": "SUPER_BAD",
                  "timestamp": "2026-12-28T10:15:30Z"
                }
                """;
        String expectedValues = Arrays.toString(Severity.values());

        // when / then
        mockMvc.perform(post("/api/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors.severity").value(allOf(
                        containsString("'SUPER_BAD'"),
                        containsString("expected one of " + expectedValues))));
    }

    @Test
    void postInvalidTimestampFormatReturnsBadRequestWithoutEnumHint() throws Exception {
        // given
        String body = """
                {
                  "host": "web-01",
                  "alertType": "CPU_HIGH",
                  "message": "CPU usage above 95%",
                  "severity": "MINOR",
                  "timestamp": "not-a-date"
                }
                """;

        // when / then
        mockMvc.perform(post("/api/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors.timestamp").value(allOf(
                        containsString("'not-a-date'"),
                        not(containsString("expected one of")))));
    }

    @Test
    void postMalformedJsonReturnsBadRequest() throws Exception {
        // given
        String body = "{bad";

        // when / then
        mockMvc.perform(post("/api/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Request body is not valid JSON"))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void postJsonArrayInsteadOfObjectReturnsBadRequest() throws Exception {
        // given
        String body = "[]";

        // when / then
        mockMvc.perform(post("/api/alerts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Request body is not valid JSON"))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void handleUnreadableWithEmptyPathReturnsGenericJsonError() {
        // given
        ApiExceptionHandler handler = new ApiExceptionHandler();
        InvalidFormatException cause = InvalidFormatException.from(null, "bad format", "x", Instant.class);
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("unreadable", cause, (HttpInputMessage) null);

        // when
        ProblemDetail result = handler.handleUnreadable(ex);

        // then
        assertEquals(HttpStatus.BAD_REQUEST.value(), result.getStatus());
        assertEquals("Request body is not valid JSON", result.getDetail());
        assertNull(result.getProperties());
    }

    @Test
    void handleUnreadableWithUnnamedPathReferenceReturnsGenericJsonError() {
        // given
        ApiExceptionHandler handler = new ApiExceptionHandler();
        InvalidFormatException cause = InvalidFormatException.from(null, "bad format", "x", Instant.class);
        cause.prependPath(new JacksonException.Reference(null, 0));
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("unreadable", cause, (HttpInputMessage) null);

        // when
        ProblemDetail result = handler.handleUnreadable(ex);

        // then
        assertEquals(HttpStatus.BAD_REQUEST.value(), result.getStatus());
        assertEquals("Request body is not valid JSON", result.getDetail());
        assertNull(result.getProperties());
    }

    @Test
    void handleUnreadableWithNullTargetTypeOmitsEnumHint() {
        // given
        ApiExceptionHandler handler = new ApiExceptionHandler();
        InvalidFormatException cause = InvalidFormatException.from(null, "bad format", "oops", null);
        cause.prependPath(new JacksonException.Reference(null, "customField"));
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("unreadable", cause, (HttpInputMessage) null);

        // when
        ProblemDetail result = handler.handleUnreadable(ex);

        // then
        assertEquals(HttpStatus.BAD_REQUEST.value(), result.getStatus());
        assertEquals("Validation failed", result.getDetail());
        assertNotNull(result.getProperties());
        @SuppressWarnings("unchecked")
        Map<String, String> errors = (Map<String, String>) result.getProperties().get("errors");
        assertEquals(1, errors.size());
        assertTrue(errors.get("customField").contains("'oops'"));
        assertFalse(errors.get("customField").contains("expected one of"));
    }
}
