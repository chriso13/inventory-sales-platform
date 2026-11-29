package com.isp.inventory.repo;

import com.isp.inventory.domain.StockItem;
import com.isp.inventory.domain.StockKey;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockItemRepository extends JpaRepository<StockItem, StockKey>, JpaSpecificationExecutor<StockItem> {

    /** Row locks of one branch taken in product-id order, so concurrent multi-line reservations cannot deadlock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockItem s where s.branchId = :branchId and s.productId in :ids order by s.productId")
    List<StockItem> lockAll(@Param("branchId") UUID branchId, @Param("ids") Collection<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockItem s where s.branchId = :branchId and s.productId = :id")
    Optional<StockItem> lockById(@Param("branchId") UUID branchId, @Param("id") UUID id);

    /** Every branch row of one product (product data changed). */
    List<StockItem> findByProductId(UUID productId);

    Optional<StockItem> findByBranchIdAndProductId(UUID branchId, UUID productId);
}
