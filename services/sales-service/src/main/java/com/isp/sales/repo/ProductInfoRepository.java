package com.isp.sales.repo;

import com.isp.sales.domain.ProductInfo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ProductInfoRepository extends JpaRepository<ProductInfo, UUID> {

    /** Active products sold in one branch. */
    @Query("select p from ProductInfo p where p.active = true and exists (select 1 from ProductBranchInfo b "
            + "where b.productId = p.productId and b.branchId = :branchId and b.active = true) "
            + "and (lower(p.sku) like :q or lower(p.name) like :q or lower(coalesce(p.barcode,'')) like :q)")
    Page<ProductInfo> searchActiveInBranch(@Param("branchId") UUID branchId, @Param("q") String like, Pageable pageable);

    @Query("select p from ProductInfo p where p.active = true and (lower(p.sku) like :q or lower(p.name) like :q "
            + "or lower(coalesce(p.barcode,'')) like :q)")
    Page<ProductInfo> searchActive(@Param("q") String like, Pageable pageable);
}
