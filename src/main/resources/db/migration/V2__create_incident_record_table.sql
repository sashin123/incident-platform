CREATE TABLE incident_record
(
    id                        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    fingerprint               VARCHAR(356) NOT NULL,
    sn_sys_id                 VARCHAR(64)  NULL,
    sn_number                 VARCHAR(40)  NULL,
    correlation_id            VARCHAR(100) NOT NULL UNIQUE,
    current_urgency           VARCHAR(20)  NOT NULL,
    parent_incident_record_id BIGINT       NULL REFERENCES incident_record (id),
    problem_record_id         BIGINT       NULL,
    active                    BOOLEAN      NOT NULL DEFAULT true,
    created_at                TIMESTAMPTZ  NOT NULL
);

CREATE UNIQUE INDEX uq_active_incident_per_fingerprint ON incident_record (fingerprint) WHERE active = true;

ALTER TABLE alert
    ADD CONSTRAINT fk_alert_incident_record
        FOREIGN KEY (incident_record_id)
            REFERENCES incident_record (id);