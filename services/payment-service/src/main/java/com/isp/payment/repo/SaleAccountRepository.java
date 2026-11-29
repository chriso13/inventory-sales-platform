package com.isp.payment.repo;

import com.isp.payment.domain.SaleAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SaleAccountRepository extends JpaRepository<SaleAccount, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from SaleAccount a where a.saleId = :saleId")
    Optional<SaleAccount> lockBySaleId(@Param("saleId") UUID saleId);
}
