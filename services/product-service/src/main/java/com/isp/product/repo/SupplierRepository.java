package com.isp.product.repo;

import com.isp.product.domain.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SupplierRepository extends JpaRepository<Supplier, UUID> {
    boolean existsByNameIgnoreCase(String name);
}
