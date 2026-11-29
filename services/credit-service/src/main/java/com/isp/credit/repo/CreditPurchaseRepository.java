package com.isp.credit.repo;

import com.isp.credit.domain.CreditPurchase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditPurchaseRepository extends JpaRepository<CreditPurchase, UUID> {

    Optional<CreditPurchase> findBySaleId(UUID saleId);

    List<CreditPurchase> findByAccountIdOrderByPurchasedAtDesc(UUID accountId);

    /** Unpaid purchases, oldest due date first: the order repayments are applied in. */
    @Query("select p from CreditPurchase p where p.accountId = :accountId "
            + "and p.status = com.isp.credit.domain.PurchaseStatus.OPEN and p.remaining > 0 "
            + "order by p.dueDate asc, p.purchasedAt asc")
    List<CreditPurchase> openForAccount(@Param("accountId") UUID accountId);

    @Query("select p from CreditPurchase p where p.status = com.isp.credit.domain.PurchaseStatus.OPEN "
            + "and p.remaining > 0 and p.dueDate <= :horizon "
            + "and (p.lastRemindedOn is null or p.lastRemindedOn <= :cutoff) order by p.dueDate asc")
    List<CreditPurchase> dueForReminder(@Param("horizon") LocalDate horizon, @Param("cutoff") LocalDate cutoff);
}
