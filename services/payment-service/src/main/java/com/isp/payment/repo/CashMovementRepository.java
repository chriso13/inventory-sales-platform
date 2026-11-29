package com.isp.payment.repo;

import com.isp.payment.domain.CashMovement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CashMovementRepository extends JpaRepository<CashMovement, UUID> {
    List<CashMovement> findByShiftIdOrderByCreatedAtAsc(UUID shiftId);
}
