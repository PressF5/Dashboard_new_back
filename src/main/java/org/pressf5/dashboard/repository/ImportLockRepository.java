
package org.pressf5.dashboard.repository;

import lombok.AllArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.stereotype.Repository;

@Repository
@AllArgsConstructor
public class ImportLockRepository {

    private final JdbcTemplate jdbcTemplate;

    public void lockSnapshotDate(int namespace, int snapshotDay) {
        jdbcTemplate.execute(
                "select pg_advisory_xact_lock(?, ?)",
                (PreparedStatementCallback<Void>) statement -> {
                    statement.setInt(1, namespace);
                    statement.setInt(2, snapshotDay);
                    statement.execute();
                    return null;
                }
        );
    }
}
