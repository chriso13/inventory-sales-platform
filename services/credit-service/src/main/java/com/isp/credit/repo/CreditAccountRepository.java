package com.isp.credit.repo;

import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CreditAccountRepository extends JpaRepository<CreditAccount, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CreditAccount a where a.id = :id")
    Optional<CreditAccount> lockById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CreditAccount a where a.customerId = :customerId")
    Optional<CreditAccount> lockByCustomerId(@Param("customerId") UUID customerId);

    Optional<CreditAccount> findByCustomerId(UUID customerId);

    boolean existsByCustomerId(UUID customerId);

    @Query(value = "select a from CreditAccount a, CustomerRef c where c.customerId = a.customerId "
            + "and (lower(c.displayName) like :q or lower(a.accountNumber) like :q)",
            countQuery = "select count(a) from CreditAccount a, CustomerRef c where c.customerId = a.customerId "
                    + "and (lower(c.displayName) like :q or lower(a.accountNumber) like :q)")
    Page<CreditAccount> search(@Param("q") String q, Pageable pageable);

    @Query(value = "select a from CreditAccount a, CustomerRef c where c.customerId = a.customerId "
            + "and a.status = :status and (lower(c.displayName) like :q or lower(a.accountNumber) like :q)",
            countQuery = "select count(a) from CreditAccount a, CustomerRef c where c.customerId = a.customerId "
                    + "and a.status = :status and (lower(c.displayName) like :q or lower(a.accountNumber) like :q)")
    Page<CreditAccount> searchByStatus(@Param("q") String q, @Param("status") CreditStatus status, Pageable pageable);
}
