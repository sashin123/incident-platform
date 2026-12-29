package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.routing.Urgency;
import jakarta.persistence.*;

import java.time.Instant;

@Entity
public class IncidentRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String fingerprint;
    private String snSysId;
    private String snNumber;
    private String correlationId;

    @Enumerated(EnumType.STRING)
    private Urgency currentUrgency;

    private Long parentIncidentRecordId;

    private Long problemRecordId;

    public void setSnSysId(String snSysId) {
        this.snSysId = snSysId;
    }

    public void setSnNumber(String snNumber) {
        this.snNumber = snNumber;
    }

    public void setCurrentUrgency(Urgency currentUrgency) {
        this.currentUrgency = currentUrgency;
    }

    public void setParentIncidentRecordId(Long parentIncidentRecordId) {
        this.parentIncidentRecordId = parentIncidentRecordId;
    }

    public void setProblemRecordId(Long problemRecordId) {
        this.problemRecordId = problemRecordId;
    }
    public void setActive(boolean active){
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public String getSnSysId() {
        return snSysId;
    }

    public String getSnNumber() {
        return snNumber;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Urgency getCurrentUrgency() {
        return currentUrgency;
    }

    public Long getParentIncidentRecordId() {
        return parentIncidentRecordId;
    }

    public Long getProblemRecordId() {
        return problemRecordId;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    private boolean active;

    private Instant createdAt;

    protected IncidentRecord(){}

    public IncidentRecord(String fingerprint, String correlationId, Urgency currentUrgency){
        this.fingerprint = fingerprint;
        this.correlationId = correlationId;
        this.currentUrgency = currentUrgency;
        this.active = true;
        this.createdAt = Instant.now();
    }
}
