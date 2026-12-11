package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.SpoOrganization;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SpoOrganizationRepository extends JpaRepository<SpoOrganization, Long> {

    Optional<SpoOrganization> findByName(String name);

    Optional<SpoOrganization> findByNameIgnoreCase(String name);

    List<SpoOrganization> findAllByOrderByNameAsc();
}
