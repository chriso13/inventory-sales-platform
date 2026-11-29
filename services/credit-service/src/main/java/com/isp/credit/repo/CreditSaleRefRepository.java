package com.isp.credit.repo;

import com.isp.credit.domain.CreditSaleRef;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CreditSaleRefRepository extends JpaRepository<CreditSaleRef, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CreditSaleRef s where s.saleId = :saleId")
    Optional<CreditSaleRef> lockBySaleId(@Param("saleId") UUID saleId);
}
