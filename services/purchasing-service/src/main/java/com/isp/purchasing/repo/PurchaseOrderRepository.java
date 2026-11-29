package com.isp.purchasing.repo;

import com.isp.purchasing.domain.PoStatus;
import com.isp.purchasing.domain.PurchaseOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Optional;
import java.util.UUID;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    @Query("select p from PurchaseOrder p where (:branchId is null or p.branchId = :branchId) "
            + "and (:status is null or p.status = :status) and (:supplierId is null or p.supplierId = :supplierId) "
            + "and (:q is null or lower(p.number) like :q or lower(p.supplierName) like :q)")
    Page<PurchaseOrder> search(@Param("branchId") UUID branchId, @Param("status") PoStatus status,
                               @Param("supplierId") UUID supplierId, @Param("q") String q, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PurchaseOrder p where p.id = :id")
    Optional<PurchaseOrder> lockById(@Param("id") UUID id);

    boolean existsBySupplierId(UUID supplierId);
}
