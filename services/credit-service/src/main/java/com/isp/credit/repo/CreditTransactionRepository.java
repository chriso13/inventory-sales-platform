package com.isp.credit.repo;

import com.isp.credit.domain.CreditTransaction;
import com.isp.credit.domain.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CreditTransactionRepository extends JpaRepository<CreditTransaction, UUID> {

    Page<CreditTransaction> findByAccountIdOrderByCreatedAtDescSeqDesc(UUID accountId, Pageable pageable);

    Page<CreditTransaction> findByAccountIdAndTypeOrderByCreatedAtDescSeqDesc(UUID accountId, TransactionType type,
                                                                              Pageable pageable);

    @Query("select t from CreditTransaction t where t.accountId = :accountId and t.createdAt >= :from "
            + "and t.createdAt < :to order by t.createdAt asc, t.seq asc")
    List<CreditTransaction> between(@Param("accountId") UUID accountId, @Param("from") Instant from,
                                    @Param("to") Instant to);
}
