package com.isp.inventory.repo;

import com.isp.inventory.domain.StockConversion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockConversionRepository extends JpaRepository<StockConversion, UUID> {

    Optional<StockConversion> findByIdempotencyKey(String idempotencyKey);

    /** user and q are matched in lower case (callers pass an empty string for "no filter"). */
    @Query("select c from StockConversion c where (:branchId is null or c.branchId = :branchId) "
            + "and (:productId is null or c.productId = :productId) "
            + "and (:user = '' or lower(c.performedBy) like concat('%', :user, '%')) "
            + "and (:q = '' or lower(c.productName) like concat('%', :q, '%') or lower(c.sku) like concat('%', :q, '%') "
            + "     or lower(c.number) like concat('%', :q, '%')) "
            + "and c.createdAt >= :from and c.createdAt < :to")
    Page<StockConversion> search(@Param("branchId") UUID branchId, @Param("productId") UUID productId,
                                 @Param("user") String user, @Param("q") String q,
                                 @Param("from") Instant from, @Param("to") Instant to, Pageable pageable);

    @Query("select c from StockConversion c where (:branchId is null or c.branchId = :branchId) "
            + "and c.createdAt >= :from and c.createdAt < :to order by c.createdAt desc")
    List<StockConversion> inPeriod(@Param("branchId") UUID branchId, @Param("from") Instant from,
                                   @Param("to") Instant to);
}
