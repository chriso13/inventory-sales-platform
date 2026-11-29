package com.isp.reporting.repo;

import com.isp.reporting.domain.ReportHeader;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReportHeaderRepository extends JpaRepository<ReportHeader, UUID> {
    List<ReportHeader> findAllByOrderByNameAsc();
    boolean existsByNameIgnoreCase(String name);
    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);
    Optional<ReportHeader> findByDefaultHeaderTrue();

    @Modifying
    @Query("update ReportHeader h set h.defaultHeader = false where h.defaultHeader = true and h.id <> :keep")
    int clearDefaultExcept(@Param("keep") UUID keep);
}
