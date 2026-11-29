package com.isp.sales.repo;

import com.isp.sales.domain.ProductBranchInfo;
import com.isp.sales.domain.ProductBranchInfoId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProductBranchInfoRepository extends JpaRepository<ProductBranchInfo, ProductBranchInfoId> {

    List<ProductBranchInfo> findByBranchIdAndActiveTrueAndProductIdIn(UUID branchId, Collection<UUID> productIds);
}
