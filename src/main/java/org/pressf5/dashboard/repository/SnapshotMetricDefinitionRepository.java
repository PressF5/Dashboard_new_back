package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.SnapshotMetricDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SnapshotMetricDefinitionRepository extends JpaRepository<SnapshotMetricDefinition, Long> {

    List<SnapshotMetricDefinition> findAllBySnapshot_IdAndMetricKeyStartingWithOrderByMetricOrderAsc(Long snapshotId, String prefix);

    void deleteAllBySnapshot_Id(Long snapshotId);
}
