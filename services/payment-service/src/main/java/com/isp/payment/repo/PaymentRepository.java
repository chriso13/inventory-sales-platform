package com.isp.payment.repo;

import com.isp.payment.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    List<Payment> findBySaleIdOrderByCreatedAt(UUID saleId);

    Optional<Payment> findByIdempotencyKey(String key);

    Optional<Payment> findByCardIntentId(String intentId);

    @Query("select count(p) > 0 from Payment p where p.method = com.isp.payment.domain.PaymentMethod.CHECK "
            + "and lower(p.checkBank) = lower(:bank) and p.checkNumber = :number and p.status in "
            + "(com.isp.payment.domain.PaymentStatus.AWAITING_CLEARANCE, com.isp.payment.domain.PaymentStatus.SUCCEEDED, "
            + "com.isp.payment.domain.PaymentStatus.PARTIALLY_REFUNDED, com.isp.payment.domain.PaymentStatus.REFUNDED)")
    boolean liveCheckExists(@Param("bank") String bank, @Param("number") String number);
}
