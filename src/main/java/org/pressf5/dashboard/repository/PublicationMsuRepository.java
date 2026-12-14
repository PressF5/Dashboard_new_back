package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.PublicationMsu;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PublicationMsuRepository extends JpaRepository<PublicationMsu, Long> {

    Optional<PublicationMsu> findBySourceCode(String sourceCode);

    List<PublicationMsu> findAllByActiveTrueOrderByNameAsc();
}