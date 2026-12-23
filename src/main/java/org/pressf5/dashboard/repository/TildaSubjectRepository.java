package org.pressf5.dashboard.repository;

import org.pressf5.dashboard.entity.TildaSubject;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TildaSubjectRepository extends JpaRepository<TildaSubject, Long> {
    List<TildaSubject> findAllByOrderByDisplayOrderAscNameAsc();
    List<TildaSubject> findAllByActiveTrueOrderByDisplayOrderAscNameAsc();
    Optional<TildaSubject> findByNameIgnoreCase(String name);
    Optional<TildaSubject> findByPageUrlIgnoreCase(String pageUrl);
}
