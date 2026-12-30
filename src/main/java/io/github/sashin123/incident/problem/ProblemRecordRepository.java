package io.github.sashin123.incident.problem;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProblemRecordRepository extends JpaRepository<ProblemRecord, Long> {

    Optional<ProblemRecord> findByFingerprintAndActiveTrue(String fingerprint);
}
