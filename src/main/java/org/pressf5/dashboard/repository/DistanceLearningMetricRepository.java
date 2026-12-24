package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.DistanceLearningMetric;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface DistanceLearningMetricRepository extends JpaRepository<DistanceLearningMetric, Long> {
    List<DistanceLearningMetric> findAllBySnapshot_IdOrderByDisplayOrderAsc(Long snapshotId);

    @Modifying
    @Query("delete from DistanceLearningMetric metric where metric.snapshot.id = :snapshotId")
    void deleteAllBySnapshotId(@Param("snapshotId") Long snapshotId);
}
