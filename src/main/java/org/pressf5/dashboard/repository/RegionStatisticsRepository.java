package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.RegionStatistics;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RegionStatisticsRepository extends JpaRepository<RegionStatistics, Long> {

    Optional<RegionStatistics> findBySnapshot_Id(Long snapshotId);

    void deleteBySnapshot_Id(Long snapshotId);
}