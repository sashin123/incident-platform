package io.github.sashin123.incident.problem;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import java.time.Instant;

@Entity
public class ProblemRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String fingerprint;
    private String snSysId;
    private String snNumber;
    private boolean active;
    private Instant createdAt;

    protected ProblemRecord(){}

    public ProblemRecord(String fingerprint, Instant createdAt){
        this.fingerprint = fingerprint;
        this.createdAt = createdAt;
        this.active = true;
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

    public void setSnSysId(String snSysId) {
        this.snSysId = snSysId;
    }

    public void setSnNumber(String snNumber) {
        this.snNumber = snNumber;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
