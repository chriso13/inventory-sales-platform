package com.isp.payment.repo;

import com.isp.payment.domain.RegisterShift;
import com.isp.payment.domain.ShiftStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegisterShiftRepository extends JpaRepository<RegisterShift, UUID> {

    @Query("select s from RegisterShift s where (:branchId is null or s.branchId = :branchId) "
            + "and (:status is null or s.status = :status) "
            + "and (:needsReview = false or (s.reviewRequired = true and s.reviewedAt is null))")
    Page<RegisterShift> search(@Param("branchId") UUID branchId, @Param("status") ShiftStatus status,
                               @Param("needsReview") boolean needsReview, Pageable pageable);

    Optional<RegisterShift> findFirstByOpenedByAndStatus(String openedBy, ShiftStatus status);

    boolean existsByRegisterIdAndStatus(UUID registerId, ShiftStatus status);

    List<RegisterShift> findByBranchIdAndStatus(UUID branchId, ShiftStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RegisterShift s where s.id = :id")
    Optional<RegisterShift> lockById(@Param("id") UUID id);
}
