package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.TildaStatisticsSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TildaStatisticsSnapshotRepository extends JpaRepository<TildaStatisticsSnapshot, Long> {
    Optional<TildaStatisticsSnapshot> findByUploadedBy_IdAndSnapshotDate(Long uploadedById, LocalDate snapshotDate);
    Optional<TildaStatisticsSnapshot> findTopByUploadedBy_IdOrderBySnapshotDateDesc(Long uploadedById);
    List<TildaStatisticsSnapshot> findAllByUploadedBy_IdOrderBySnapshotDateDesc(Long uploadedById);

    Optional<TildaStatisticsSnapshot> findTopBySnapshotDateOrderByUploadedAtDesc(LocalDate snapshotDate);
    Optional<TildaStatisticsSnapshot> findTopByOrderBySnapshotDateDescUploadedAtDesc();
    List<TildaStatisticsSnapshot> findAllByOrderBySnapshotDateDesc();
}
