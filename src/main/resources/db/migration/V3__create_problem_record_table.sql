CREATE TABLE problem_record
(
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    fingerprint VARCHAR(356) NOT NULL,
    sn_sys_id   VARCHAR(64)  NULL,
    sn_number   VARCHAR(40)  NULL,
    active      BOOLEAN      NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ  NOT NULL
);

CREATE UNIQUE INDEX uq_active_problem_per_fingerprint ON problem_record (fingerprint) WHERE active = true;

ALTER TABLE incident_record
    ADD CONSTRAINT fk_incident_problem_record FOREIGN KEY (problem_record_id) REFERENCES problem_record (id);