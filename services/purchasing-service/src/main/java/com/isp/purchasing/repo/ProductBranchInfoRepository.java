package com.isp.purchasing.repo;

import com.isp.purchasing.domain.ProductBranchInfo;
import com.isp.purchasing.domain.ProductBranchInfoId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProductBranchInfoRepository extends JpaRepository<ProductBranchInfo, ProductBranchInfoId> {
    List<ProductBranchInfo> findByBranchIdAndActiveTrueAndProductIdIn(UUID branchId, Collection<UUID> productIds);

    List<ProductBranchInfo> findByBranchIdAndActiveTrue(UUID branchId);
}
