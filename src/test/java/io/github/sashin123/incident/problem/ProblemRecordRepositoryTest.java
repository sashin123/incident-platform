package io.github.sashin123.incident.problem;

import io.github.sashin123.incident.dedupe.IncidentRecord;
import io.github.sashin123.incident.dedupe.IncidentRecordRepository;
import io.github.sashin123.incident.routing.Urgency;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class ProblemRecordRepositoryTest {

    @Autowired
    private ProblemRecordRepository repository;

    @Autowired
    private IncidentRecordRepository incidentRecordRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void saveAndReadBackProblemRecordWithNullableServiceNowFields() {
        // given
        Instant createdAt = Instant.parse("2026-12-30T12:00:00Z");
        ProblemRecord record = new ProblemRecord("web-01:CPU_HIGH", createdAt);

        // when
        ProblemRecord saved = repository.saveAndFlush(record);
        entityManager.clear();
        Optional<ProblemRecord> found = repository.findById(saved.getId());

        // then
        assertTrue(found.isPresent());
        ProblemRecord loaded = found.get();
        assertNotNull(loaded.getId());
        assertEquals("web-01:CPU_HIGH", loaded.getFingerprint());
        assertNull(loaded.getSnSysId());
        assertNull(loaded.getSnNumber());
        assertTrue(loaded.isActive());
        assertEquals(createdAt, loaded.getCreatedAt());
    }

    @Test
    void saveAndReadBackProblemRecordWithServiceNowFields() {
        // given
        Instant createdAt = Instant.parse("2026-12-30T12:05:00Z");
        ProblemRecord record = new ProblemRecord("web-02:MEM_HIGH", createdAt);
        record.setSnSysId("prb-sys-id-001");
        record.setSnNumber("PRB0001001");

        // when
        ProblemRecord saved = repository.saveAndFlush(record);
        entityManager.clear();
        Optional<ProblemRecord> found = repository.findById(saved.getId());

        // then
        assertTrue(found.isPresent());
        ProblemRecord loaded = found.get();
        assertEquals("prb-sys-id-001", loaded.getSnSysId());
        assertEquals("PRB0001001", loaded.getSnNumber());
    }

    @Test
    void findByFingerprintAndActiveTrueReturnsActiveRecordAndIgnoresInactive() {
        // given
        Instant base = Instant.parse("2026-12-30T12:10:00Z");
        ProblemRecord inactive = new ProblemRecord("db-01:CONN_LIMIT", base);
        inactive.setActive(false);
        repository.saveAndFlush(inactive);

        ProblemRecord active = new ProblemRecord("db-01:CONN_LIMIT", base.plusSeconds(60));
        repository.saveAndFlush(active);
        entityManager.clear();

        // when
        Optional<ProblemRecord> found = repository.findByFingerprintAndActiveTrue("db-01:CONN_LIMIT");

        // then
        assertTrue(found.isPresent());
        ProblemRecord loaded = found.get();
        assertEquals(active.getId(), loaded.getId());
        assertTrue(loaded.isActive());
        assertEquals(base.plusSeconds(60), loaded.getCreatedAt());
    }

    @Test
    void findByFingerprintAndActiveTrueReturnsEmptyWhenOnlyInactiveRecordExists() {
        // given
        ProblemRecord inactive = new ProblemRecord("db-02:DISK_FULL", Instant.parse("2026-12-30T12:15:00Z"));
        inactive.setActive(false);
        repository.saveAndFlush(inactive);
        entityManager.clear();

        // when
        Optional<ProblemRecord> found = repository.findByFingerprintAndActiveTrue("db-02:DISK_FULL");

        // then
        assertEquals(Optional.empty(), found);
    }

    @Test
    void saveAndFlushSecondActiveProblemWithSameFingerprintThrowsDataIntegrityViolation() {
        // given
        Instant base = Instant.parse("2026-12-30T12:20:00Z");
        repository.saveAndFlush(new ProblemRecord("app-01:OOM", base));
        ProblemRecord second = new ProblemRecord("app-01:OOM", base.plusSeconds(30));

        // when / then
        DataIntegrityViolationException ex = assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(second)
        );
        assertTrue(
                ex.getMostSpecificCause().getMessage().contains("uq_active_problem_per_fingerprint"),
                () -> "Expected violation of uq_active_problem_per_fingerprint, got: " + ex.getMostSpecificCause().getMessage()
        );
    }

    @Test
    void saveAndFlushActiveProblemSucceedsAlongsideInactiveProblemWithSameFingerprint() {
        // given
        Instant base = Instant.parse("2026-12-30T12:25:00Z");
        ProblemRecord inactive = new ProblemRecord("app-02:TIMEOUT", base);
        inactive.setActive(false);
        repository.saveAndFlush(inactive);

        ProblemRecord active = new ProblemRecord("app-02:TIMEOUT", base.plusSeconds(120));

        // when
        ProblemRecord savedActive = repository.saveAndFlush(active);
        entityManager.clear();

        // then
        Optional<ProblemRecord> found = repository.findByFingerprintAndActiveTrue("app-02:TIMEOUT");
        assertTrue(found.isPresent());
        assertEquals(savedActive.getId(), found.get().getId());
        assertTrue(found.get().isActive());
    }

    @Test
    void saveAndFlushTwoActiveProblemsWithDifferentFingerprintsSucceeds() {
        // given
        Instant base = Instant.parse("2026-12-30T12:30:00Z");
        ProblemRecord first = new ProblemRecord("cache-01:EVICT_SPIKE", base);
        ProblemRecord second = new ProblemRecord("cache-02:LATENCY_HIGH", base);

        // when
        ProblemRecord savedFirst = repository.saveAndFlush(first);
        ProblemRecord savedSecond = repository.saveAndFlush(second);
        entityManager.clear();

        // then
        assertEquals(savedFirst.getId(), repository.findByFingerprintAndActiveTrue("cache-01:EVICT_SPIKE").orElseThrow().getId());
        assertEquals(savedSecond.getId(), repository.findByFingerprintAndActiveTrue("cache-02:LATENCY_HIGH").orElseThrow().getId());
    }

    @Test
    void saveAndFlushIncidentLinkedToExistingProblemRecordSucceeds() {
        // given
        ProblemRecord problem = repository.saveAndFlush(new ProblemRecord("api-01:ERROR_RATE", Instant.parse("2026-12-30T12:35:00Z")));
        IncidentRecord incident = new IncidentRecord("api-01:ERROR_RATE", "corr-prb-link-001", Urgency.HIGH);
        incident.setProblemRecordId(problem.getId());

        // when
        IncidentRecord savedIncident = incidentRecordRepository.saveAndFlush(incident);
        entityManager.clear();

        // then
        IncidentRecord loaded = incidentRecordRepository.findById(savedIncident.getId()).orElseThrow();
        assertEquals(problem.getId(), loaded.getProblemRecordId());
    }

    @Test
    void saveAndFlushIncidentWithNonexistentProblemRecordIdThrowsDataIntegrityViolation() {
        // given
        IncidentRecord incident = new IncidentRecord("api-02:ERROR_RATE", "corr-prb-bad-fk-001", Urgency.HIGH);
        incident.setProblemRecordId(Long.MAX_VALUE);

        // when / then
        DataIntegrityViolationException ex = assertThrows(
                DataIntegrityViolationException.class,
                () -> incidentRecordRepository.saveAndFlush(incident)
        );
        assertTrue(
                ex.getMostSpecificCause().getMessage().contains("fk_incident_problem_record"),
                () -> "Expected violation of fk_incident_problem_record, got: " + ex.getMostSpecificCause().getMessage()
        );
    }
}
