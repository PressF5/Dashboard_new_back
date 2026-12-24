package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.TildaStatisticsItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TildaStatisticsItemRepository extends JpaRepository<TildaStatisticsItem, Long> {
    @Query("select item from TildaStatisticsItem item where item.snapshot.id = :snapshotId order by item.snapshotDisplayOrder asc, item.snapshotSubjectName asc")
    List<TildaStatisticsItem> findSnapshotItems(@Param("snapshotId") Long snapshotId);

    @Modifying
    @Query("delete from TildaStatisticsItem item where item.snapshot.id = :snapshotId")
    void deleteAllBySnapshotId(@Param("snapshotId") Long snapshotId);
}
