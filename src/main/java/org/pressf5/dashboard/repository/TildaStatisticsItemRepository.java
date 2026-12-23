package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.TildaStatisticsItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TildaStatisticsItemRepository extends JpaRepository<TildaStatisticsItem, Long> {
    List<TildaStatisticsItem> findAllBySnapshot_IdOrderBySubject_DisplayOrderAscSubject_NameAsc(Long snapshotId);
    void deleteAllBySnapshot_Id(Long snapshotId);
}
