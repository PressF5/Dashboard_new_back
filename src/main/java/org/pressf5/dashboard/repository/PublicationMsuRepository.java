package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.PublicationMsu;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PublicationMsuRepository extends JpaRepository<PublicationMsu, Long> {

    @Query(value = """
            SELECT *
            FROM publication_msu
            WHERE LOWER(
                REGEXP_REPLACE(
                    BTRIM(name),
                    '[[:space:]]+',
                    ' ',
                    'g'
                )
            ) = LOWER(
                REGEXP_REPLACE(
                    BTRIM(:name),
                    '[[:space:]]+',
                    ' ',
                    'g'
                )
            )
            LIMIT 1
            """, nativeQuery = true)
    Optional<PublicationMsu> findByNormalizedName(@Param("name") String name);

    List<PublicationMsu> findAllByActiveTrueOrderByNameAsc();
}