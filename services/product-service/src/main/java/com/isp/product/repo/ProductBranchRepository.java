package com.isp.product.repo;

import com.isp.product.domain.ProductBranch;
import com.isp.product.domain.ProductBranchId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProductBranchRepository extends JpaRepository<ProductBranch, ProductBranchId> {

    List<ProductBranch> findByProductIdOrderByBranchId(UUID productId);

    boolean existsByProductIdAndBranchIdAndActiveTrue(UUID productId, UUID branchId);

    List<ProductBranch> findByBranchIdAndActiveTrueAndProductIdIn(UUID branchId, java.util.Collection<UUID> productIds);
}
