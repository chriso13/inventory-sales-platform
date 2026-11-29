package com.isp.sales.repo;

import com.isp.sales.domain.SaleReturn;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SaleReturnRepository extends JpaRepository<SaleReturn, UUID> {
    List<SaleReturn> findBySaleIdOrderByCreatedAt(UUID saleId);
}
