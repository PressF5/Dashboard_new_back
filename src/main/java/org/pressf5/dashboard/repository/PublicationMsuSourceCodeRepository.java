package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.PublicationMsuSourceCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PublicationMsuSourceCodeRepository extends JpaRepository<PublicationMsuSourceCode, Long> {

    Optional<PublicationMsuSourceCode> findBySourceCode(String sourceCode);
}