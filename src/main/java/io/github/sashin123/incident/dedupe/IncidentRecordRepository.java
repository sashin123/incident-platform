package io.github.sashin123.incident.dedupe;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IncidentRecordRepository extends JpaRepository<IncidentRecord, Long> {

    Optional<IncidentRecord> findByFingerprintAndActiveTrue(String fingerprint);
}
