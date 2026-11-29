package com.isp.payment.repo;

import com.isp.payment.domain.Refund;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID> {
    List<Refund> findBySaleIdOrderByCreatedAt(UUID saleId);
    boolean existsByReturnId(UUID returnId);
}
