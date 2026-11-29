package com.isp.payment.repo;

import com.isp.payment.domain.Register;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RegisterRepository extends JpaRepository<Register, UUID> {
    @Query("select r from Register r where (:branchId is null or r.branchId = :branchId) order by r.branchId, r.name")
    List<Register> forBranch(@Param("branchId") UUID branchId);

    boolean existsByBranchIdAndNameIgnoreCase(UUID branchId, String name);
}
