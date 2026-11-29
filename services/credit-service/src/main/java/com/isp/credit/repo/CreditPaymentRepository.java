package com.isp.credit.repo;

import com.isp.credit.domain.CreditPayment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreditPaymentRepository extends JpaRepository<CreditPayment, UUID> {

    Optional<CreditPayment> findByIdempotencyKey(String key);

    Optional<CreditPayment> findByCardIntentId(String intentId);

    /** Scalar read (does not load the entity), so the account can be locked before the payment is read. */
    @Query("select p.accountId from CreditPayment p where p.id = :id")
    Optional<UUID> accountIdOf(@Param("id") UUID id);

    Page<CreditPayment> findByAccountIdOrderByCreatedAtDesc(UUID accountId, Pageable pageable);

    List<CreditPayment> findByAccountIdOrderByCreatedAtAsc(UUID accountId);

    /** Money promised but not yet confirmed (checks not cleared, cards not confirmed). */
    @Query("select coalesce(sum(p.amount), 0) from CreditPayment p where p.accountId = :accountId "
            + "and p.status = com.isp.credit.domain.PaymentStatus.PENDING")
    BigDecimal pendingTotal(@Param("accountId") UUID accountId);

    @Query("select count(p) > 0 from CreditPayment p where p.method = com.isp.credit.domain.PaymentMethod.CHECK "
            + "and lower(p.checkBank) = lower(:bank) and p.checkNumber = :number and p.status in "
            + "(com.isp.credit.domain.PaymentStatus.PENDING, com.isp.credit.domain.PaymentStatus.SUCCEEDED)")
    boolean liveCheckExists(@Param("bank") String bank, @Param("number") String number);
}
