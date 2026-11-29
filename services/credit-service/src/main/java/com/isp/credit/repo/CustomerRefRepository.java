package com.isp.credit.repo;

import com.isp.credit.domain.CustomerRef;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface CustomerRefRepository extends JpaRepository<CustomerRef, UUID> {

    /** Active customers that do not have a credit account yet (the "new credit account" picker). */
    @Query("select c from CustomerRef c where c.active = true and lower(c.displayName) like :q "
            + "and not exists (select 1 from CreditAccount a where a.customerId = c.customerId)")
    Page<CustomerRef> searchWithoutAccount(@Param("q") String q, Pageable pageable);
}
