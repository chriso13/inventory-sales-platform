package com.isp.purchasing.repo;

import com.isp.purchasing.domain.BillStatus;
import com.isp.purchasing.domain.SupplierBill;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SupplierBillRepository extends JpaRepository<SupplierBill, UUID> {

    @Query("select b from SupplierBill b where (:branchId is null or b.branchId = :branchId) "
            + "and (:status is null or b.status = :status) and (:supplierId is null or b.supplierId = :supplierId) "
            + "and (:overdueBefore is null or (b.dueDate < :overdueBefore and b.status in "
            + "(com.isp.purchasing.domain.BillStatus.OPEN, com.isp.purchasing.domain.BillStatus.PARTIALLY_PAID))) "
            + "and (:q is null or lower(b.number) like :q or lower(b.supplierName) like :q "
            + "or lower(b.supplierInvoiceNo) like :q)")
    Page<SupplierBill> search(@Param("branchId") UUID branchId, @Param("status") BillStatus status,
                              @Param("supplierId") UUID supplierId, @Param("overdueBefore") LocalDate overdueBefore,
                              @Param("q") String q, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from SupplierBill b where b.id = :id")
    Optional<SupplierBill> lockById(@Param("id") UUID id);

    @Query("select b from SupplierBill b where (:branchId is null or b.branchId = :branchId) "
            + "and b.status in :statuses")
    List<SupplierBill> findOpen(@Param("branchId") UUID branchId, @Param("statuses") Collection<BillStatus> statuses);

    boolean existsBySupplierIdAndSupplierInvoiceNoIgnoreCaseAndStatusNot(UUID supplierId, String no, BillStatus status);

    boolean existsBySupplierId(UUID supplierId);
}
