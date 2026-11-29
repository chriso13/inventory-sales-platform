package com.isp.reporting.repo;

import com.isp.reporting.domain.Report;
import com.isp.reporting.domain.ReportOrigin;
import com.isp.reporting.domain.ReportStatus;
import com.isp.reporting.domain.ReportType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface ReportRepository extends JpaRepository<Report, UUID> {

    boolean existsByTypeAndPeriodStartAndOrigin(ReportType type, LocalDate periodStart, ReportOrigin origin);

    @Query("select r from Report r where (:type is null or r.type = :type) "
            + "and (:branchId is null or r.branchId = :branchId)")
    Page<Report> list(@Param("type") ReportType type, @Param("branchId") UUID branchId, Pageable pageable);

    default Page<Report> list(ReportType type, Pageable pageable) {
        return list(type, null, pageable);
    }

    List<Report> findByOriginAndStatusAndNotifiedAtIsNullAndCreatedAtAfter(ReportOrigin origin, ReportStatus status,
                                                                          Instant after);

    /** A scheduled report stuck in GENERATING (the service stopped mid-way) is removed so the period is retried. */
    @Modifying
    @Transactional
    @Query("delete from Report r where r.origin = com.isp.reporting.domain.ReportOrigin.SCHEDULED "
            + "and r.status = com.isp.reporting.domain.ReportStatus.GENERATING and r.createdAt < :before")
    int deleteStaleScheduled(@Param("before") Instant before);
}
