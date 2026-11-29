package com.isp.purchasing.repo;

import com.isp.purchasing.domain.SupplierPayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SupplierPaymentRepository extends JpaRepository<SupplierPayment, UUID> {
    List<SupplierPayment> findByBillIdOrderByCreatedAtAsc(UUID billId);
}
