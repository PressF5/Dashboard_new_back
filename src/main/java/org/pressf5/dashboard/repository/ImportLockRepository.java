package org.pressf5.dashboard.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ImportLockRepository extends JpaRepository<org.pressf5.dashboard.entity.StatisticsSnapshot, Long> {

    @Query(value = """
        select pg_advisory_xact_lock(:namespace, :snapshotDay)
        """, nativeQuery = true)
    Object lockSnapshotDate(@Param("namespace") int namespace, @Param("snapshotDay") int snapshotDay);
}