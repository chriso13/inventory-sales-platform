package com.isp.inventory.repo;

import com.isp.inventory.domain.MovementType;
import com.isp.inventory.domain.StockMovement;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {

    List<StockMovement> findTop10ByOrderByCreatedAtDesc();

    List<StockMovement> findTop10ByBranchIdOrderByCreatedAtDesc(UUID branchId);

    @Query("select m from StockMovement m where (:branchId is null or m.branchId = :branchId) "
            + "and (:productId is null or m.productId = :productId) "
            + "and (:type is null or m.type = :type) "
            + "and m.createdAt >= :from and m.createdAt < :to")
    Page<StockMovement> search(@Param("branchId") UUID branchId, @Param("productId") UUID productId, @Param("type") MovementType type,
                               @Param("from") Instant from, @Param("to") Instant to, Pageable pageable);
}
