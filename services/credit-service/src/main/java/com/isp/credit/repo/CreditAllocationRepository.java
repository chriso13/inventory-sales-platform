package com.isp.credit.repo;

import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.UUID;

/** Which purchase a repayment paid. Plain SQL: it is only written, and read by the report query. */
@Repository
public class CreditAllocationRepository {

    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public CreditAllocationRepository(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(UUID paymentId, UUID purchaseId, BigDecimal amount) {
        jdbc.update("insert into credit_allocations (payment_id, purchase_id, amount) values (?, ?, ?)",
                paymentId, purchaseId, amount);
    }
}
