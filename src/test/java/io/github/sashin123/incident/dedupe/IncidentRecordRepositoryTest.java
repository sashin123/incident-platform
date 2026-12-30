package io.github.sashin123.incident.dedupe;

import io.github.sashin123.incident.routing.Urgency;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Transactional
class IncidentRecordRepositoryTest {

    @Autowired
    private IncidentRecordRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void findByFingerprintAndActiveTrueReturnsSavedActiveIncident() {
        // given
        IncidentRecord record = new IncidentRecord("web-01:CPU_HIGH", "corr-active-001", Urgency.HIGH);
        repository.saveAndFlush(record);
        entityManager.clear();

        // when
        Optional<IncidentRecord> found = repository.findByFingerprintAndActiveTrue("web-01:CPU_HIGH");

        // then
        assertTrue(found.isPresent());
        IncidentRecord loaded = found.get();
        assertNotNull(loaded.getId());
        assertTrue(loaded.isActive());
        assertNotNull(loaded.getCreatedAt());
        assertEquals("web-01:CPU_HIGH", loaded.getFingerprint());
        assertEquals("corr-active-001", loaded.getCorrelationId());
        assertEquals(Urgency.HIGH, loaded.getCurrentUrgency());
    }

    @Test
    void findByFingerprintAndActiveTrueReturnsEmptyWhenOnlyInactiveIncidentExists() {
        // given
        IncidentRecord record = new IncidentRecord("web-02:DISK_FULL", "corr-inactive-001", Urgency.MEDIUM);
        record.setActive(false);
        repository.saveAndFlush(record);
        entityManager.clear();

        // when
        Optional<IncidentRecord> found = repository.findByFingerprintAndActiveTrue("web-02:DISK_FULL");

        // then
        assertEquals(Optional.empty(), found);
    }

    @Test
    void saveAndFlushSecondActiveIncidentWithSameFingerprintThrowsDataIntegrityViolation() {
        // given
        IncidentRecord first = new IncidentRecord("db-01:CONN_LIMIT", "corr-dup-fp-001", Urgency.HIGH);
        repository.saveAndFlush(first);
        IncidentRecord second = new IncidentRecord("db-01:CONN_LIMIT", "corr-dup-fp-002", Urgency.LOW);

        // when / then
        DataIntegrityViolationException ex = assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(second)
        );
        assertTrue(
                ex.getMostSpecificCause().getMessage().contains("uq_active_incident_per_fingerprint"),
                () -> "Expected violation of uq_active_incident_per_fingerprint, got: " + ex.getMostSpecificCause().getMessage()
        );
    }

    @Test
    void saveAndFlushSecondActiveIncidentWithSameFingerprintSucceedsAfterFirstDeactivated() {
        // given
        IncidentRecord first = new IncidentRecord("app-01:OOM", "corr-reopen-001", Urgency.MEDIUM);
        repository.saveAndFlush(first);
        first.setActive(false);
        repository.saveAndFlush(first);

        IncidentRecord second = new IncidentRecord("app-01:OOM", "corr-reopen-002", Urgency.HIGH);

        // when
        IncidentRecord savedSecond = repository.saveAndFlush(second);
        entityManager.clear();

        // then
        Optional<IncidentRecord> found = repository.findByFingerprintAndActiveTrue("app-01:OOM");
        assertTrue(found.isPresent());
        assertEquals(savedSecond.getId(), found.get().getId());
        assertEquals("corr-reopen-002", found.get().getCorrelationId());
        assertEquals(Urgency.HIGH, found.get().getCurrentUrgency());
        assertTrue(found.get().isActive());
    }

    @Test
    void saveAndFlushSecondActiveIncidentWithSameCorrelationIdThrowsDataIntegrityViolation() {
        // given
        IncidentRecord first = new IncidentRecord("cache-01:EVICT_SPIKE", "corr-shared-001", Urgency.LOW);
        repository.saveAndFlush(first);
        IncidentRecord second = new IncidentRecord("cache-02:LATENCY_HIGH", "corr-shared-001", Urgency.HIGH);

        // when / then
        DataIntegrityViolationException ex = assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(second)
        );
        assertTrue(
                ex.getMostSpecificCause().getMessage().contains("correlation_id"),
                () -> "Expected violation of correlation_id unique constraint, got: " + ex.getMostSpecificCause().getMessage()
        );
    }

    @Test
    void findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNullMatchesExactHostPrefix() {
        // given
        IncidentRecord matching = repository.saveAndFlush(new IncidentRecord("app-1:DB_ERROR", "corr-prefix-001", Urgency.HIGH));
        repository.saveAndFlush(new IncidentRecord("app-10:DB_ERROR", "corr-prefix-002", Urgency.HIGH));
        entityManager.clear();

        // when
        List<IncidentRecord> found = repository.findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNull("app-1:");

        // then
        assertEquals(List.of(matching.getId()), found.stream().map(IncidentRecord::getId).toList());
    }

    @Test
    void findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNullExcludesInactiveRecords() {
        // given
        IncidentRecord active = repository.saveAndFlush(new IncidentRecord("app-2:DB_ERROR", "corr-active-prefix-001", Urgency.HIGH));
        IncidentRecord inactive = new IncidentRecord("app-2:TIMEOUT", "corr-active-prefix-002", Urgency.MEDIUM);
        inactive.setActive(false);
        repository.saveAndFlush(inactive);
        entityManager.clear();

        // when
        List<IncidentRecord> found = repository.findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNull("app-2:");

        // then
        assertEquals(List.of(active.getId()), found.stream().map(IncidentRecord::getId).toList());
    }

    @Test
    void findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNullExcludesAlreadyParentedRecords() {
        // given
        IncidentRecord parent = repository.saveAndFlush(new IncidentRecord("db-2:DOWN", "corr-parent-prefix-001", Urgency.HIGH));
        IncidentRecord unparented = repository.saveAndFlush(new IncidentRecord("app-3:DB_ERROR", "corr-parent-prefix-002", Urgency.HIGH));
        IncidentRecord parented = new IncidentRecord("app-3:TIMEOUT", "corr-parent-prefix-003", Urgency.MEDIUM);
        parented.setParentIncidentRecordId(parent.getId());
        repository.saveAndFlush(parented);
        entityManager.clear();

        // when
        List<IncidentRecord> found = repository.findByFingerprintStartingWithAndActiveTrueAndParentIncidentRecordIdIsNull("app-3:");

        // then
        assertEquals(List.of(unparented.getId()), found.stream().map(IncidentRecord::getId).toList());
    }

    @Test
    void findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAscReturnsMatchingRowsInAscendingOrder() {
        // given
        Instant since = Instant.parse("2026-12-30T10:00:00Z");
        IncidentRecord latest = saveWithCreatedAt("prb-order:CPU_HIGH", "corr-since-ord-1", Urgency.HIGH, since.plusSeconds(1800), false);
        IncidentRecord earliest = saveWithCreatedAt("prb-order:CPU_HIGH", "corr-since-ord-2", Urgency.MEDIUM, since.plusSeconds(600), false);
        IncidentRecord middle = saveWithCreatedAt("prb-order:CPU_HIGH", "corr-since-ord-3", Urgency.HIGH, since.plusSeconds(1200), true);
        entityManager.clear();

        // when
        List<IncidentRecord> found = repository.findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc("prb-order:CPU_HIGH", since);

        // then
        assertEquals(List.of(earliest.getId(), middle.getId(), latest.getId()), found.stream().map(IncidentRecord::getId).toList());
    }

    @Test
    void findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAscIncludesRowAtExactBoundary() {
        // given
        Instant since = Instant.parse("2026-12-30T11:00:00Z");
        IncidentRecord atBoundary = saveWithCreatedAt("prb-boundary:DISK_FULL", "corr-since-bnd-1", Urgency.HIGH, since, true);
        entityManager.clear();

        // when
        List<IncidentRecord> found = repository.findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc("prb-boundary:DISK_FULL", since);

        // then
        assertEquals(List.of(atBoundary.getId()), found.stream().map(IncidentRecord::getId).toList());
    }

    @Test
    void findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAscExcludesOlderRowsAndDifferentFingerprint() {
        // given
        Instant since = Instant.parse("2026-12-30T12:00:00Z");
        saveWithCreatedAt("prb-filter:OOM", "corr-since-flt-1", Urgency.MEDIUM, since.minusSeconds(1), false);
        saveWithCreatedAt("prb-other:OOM", "corr-since-flt-2", Urgency.HIGH, since.plusSeconds(60), true);
        IncidentRecord matching = saveWithCreatedAt("prb-filter:OOM", "corr-since-flt-3", Urgency.HIGH, since.plusSeconds(120), true);
        entityManager.clear();

        // when
        List<IncidentRecord> found = repository.findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc("prb-filter:OOM", since);

        // then
        assertEquals(List.of(matching.getId()), found.stream().map(IncidentRecord::getId).toList());
    }

    @Test
    void findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAscReturnsEmptyWhenNoneQualify() {
        // given
        Instant since = Instant.parse("2026-12-30T13:00:00Z");
        saveWithCreatedAt("prb-empty:TIMEOUT", "corr-since-emp-1", Urgency.LOW, since.minusSeconds(60), true);
        saveWithCreatedAt("prb-different:TIMEOUT", "corr-since-emp-2", Urgency.HIGH, since.plusSeconds(60), true);
        entityManager.clear();

        // when
        List<IncidentRecord> found = repository.findByFingerprintAndCreatedAtGreaterThanEqualOrderByCreatedAtAsc("prb-empty:TIMEOUT", since);

        // then
        assertEquals(List.of(), found);
    }

    private IncidentRecord saveWithCreatedAt(String fingerprint, String correlationId, Urgency urgency, Instant createdAt, boolean active) {
        IncidentRecord record = new IncidentRecord(fingerprint, correlationId, urgency);
        record.setActive(active);
        IncidentRecord saved = repository.saveAndFlush(record);
        entityManager.createNativeQuery("UPDATE incident_record SET created_at = :createdAt WHERE id = :id")
                .setParameter("createdAt", createdAt)
                .setParameter("id", saved.getId())
                .executeUpdate();
        return saved;
    }
}
