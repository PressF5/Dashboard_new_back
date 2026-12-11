package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.SpoStatistics;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SpoStatisticsRepository
        extends JpaRepository<SpoStatistics, Long> {

    List<SpoStatistics> findAllBySnapshot_Id(Long snapshotId);

    Optional<SpoStatistics> findBySnapshot_IdAndOrganization_Id(Long snapshotId, Long organizationId);

    void deleteAllBySnapshot_Id(Long snapshotId);
}