package io.github.sashin123.incident.alert;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
public class Alert {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String fingerprint;
    private String host;
    private String message;
    private String alertType;

    @Enumerated(EnumType.STRING)
    private Severity severity;

    private Instant firedAt;
    private Instant receivedAt;

    @Enumerated(EnumType.STRING)
    private AlertStatus status;

    @Enumerated(EnumType.STRING)
    private AlertOutcome outcome;

    private Long incidentRecordId;

    protected Alert() {
    }

    public Alert(String host, String alertType, String message, Severity severity, Instant firedAt) {
        this.host = host;
        this.alertType = alertType;
        this.message = message;
        this.severity = severity;
        this.firedAt = firedAt;
        this.fingerprint = host + ":" + alertType;
        this.receivedAt = Instant.now();
        this.status = AlertStatus.RECEIVED;
    }

    public Long getId() {
        return id;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public String getHost() {
        return host;
    }

    public String getMessage() {
        return message;
    }

    public String getAlertType() {
        return alertType;
    }

    public Severity getSeverity() {
        return severity;
    }

    public Instant getFiredAt() {
        return firedAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public AlertStatus getStatus() {
        return status;
    }

    public AlertOutcome getOutcome() {
        return outcome;
    }

    public Long getIncidentRecordId() {
        return incidentRecordId;
    }

    public void setStatus(AlertStatus status) {
        this.status = status;
    }

    public void setOutcome(AlertOutcome outcome) {
        this.outcome = outcome;
    }

    public void setIncidentRecordId(Long incidentRecordId) {
        this.incidentRecordId = incidentRecordId;
    }
}
