package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.DistanceLearningSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DistanceLearningSnapshotRepository extends JpaRepository<DistanceLearningSnapshot, Long> {
    Optional<DistanceLearningSnapshot> findByUploadedBy_IdAndSnapshotDate(Long uploadedById, LocalDate snapshotDate);
    Optional<DistanceLearningSnapshot> findTopByUploadedBy_IdOrderBySnapshotDateDesc(Long uploadedById);
    List<DistanceLearningSnapshot> findAllByUploadedBy_IdOrderBySnapshotDateDesc(Long uploadedById);
    List<DistanceLearningSnapshot> findAllByOrderBySnapshotDateDesc();
    Optional<DistanceLearningSnapshot> findTopBySnapshotDateOrderByUploadedAtDesc(LocalDate snapshotDate);
}
