package com.isp.reporting.repo;

import com.isp.messaging.events.Contracts.PaymentStatusChanged;
import com.isp.messaging.events.Contracts.SaleCompleted;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import com.isp.messaging.events.Contracts.SaleReturned;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.isp.common.contract.BootstrapIds;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

/** Writes the read model. Every insert is idempotent (ON CONFLICT DO NOTHING), so redelivered events are harmless. */
@Repository
public class FactsStore {

    private final JdbcTemplate jdbc;

    public FactsStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void recordSale(SaleCompleted s) {
        BigDecimal cogs = cost(s.lines());
        int inserted = jdbc.update("""
                insert into sale_facts (sale_id, sale_number, customer_id, cashier_id, completed_at, subtotal, discount,
                                        tax, total, cogs, branch_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict (sale_id) do nothing
                """, s.saleId(), s.saleNumber(), s.customerId(), s.cashierId(), Timestamp.from(s.completedAt()),
                s.subtotal(), s.discountAmount(), s.taxAmount(), s.total(), cogs, branch(s.branchId()));
        if (inserted == 0) {
            return;
        }
        for (SaleCompletedLine l : s.lines()) {
            jdbc.update("""
                    insert into sale_line_facts (sale_id, product_id, sku, name, quantity, unit_price, unit_cost)
                    values (?, ?, ?, ?, ?, ?, ?) on conflict do nothing
                    """, s.saleId(), l.productId(), l.sku(), l.name(), l.quantity(), l.unitPrice(), unit(l));
        }
    }

    public void recordReturn(SaleReturned r) {
        int inserted = jdbc.update("""
                insert into return_facts (return_id, sale_id, returned_at, amount, revenue_ex_tax, cost, branch_id)
                values (?, ?, ?, ?, ?, ?, ?) on conflict (return_id) do nothing
                """, r.returnId(), r.saleId(), Timestamp.from(r.occurredAt()), r.amount(), r.revenueExTax(),
                cost(r.lines()), branch(r.branchId()));
        if (inserted == 0) {
            return;
        }
        for (SaleCompletedLine l : r.lines()) {
            jdbc.update("""
                    insert into return_line_facts (return_id, product_id, sku, name, quantity, unit_price, unit_cost)
                    values (?, ?, ?, ?, ?, ?, ?) on conflict do nothing
                    """, r.returnId(), l.productId(), l.sku(), l.name(), l.quantity(), l.unitPrice(), unit(l));
        }
    }

    /** Money counts when the payment succeeds (a check: when it clears). */
    public void recordPayment(PaymentStatusChanged p) {
        jdbc.update("""
                insert into payment_facts (payment_id, sale_id, method, amount, received_at, branch_id)
                values (?, ?, ?, ?, ?, ?) on conflict (payment_id) do nothing
                """, p.paymentId(), p.saleId(), p.method(), p.amount(), Timestamp.from(p.occurredAt()),
                branch(p.branchId()));
    }

    /** Events from before branches existed carry no branch: they belong to the Main Branch. */
    private static UUID branch(UUID id) {
        return id == null ? BootstrapIds.MAIN_BRANCH_ID : id;
    }

    private static BigDecimal unit(SaleCompletedLine l) {
        return l.unitCost() == null ? BigDecimal.ZERO : l.unitCost();
    }

    private static BigDecimal cost(List<SaleCompletedLine> lines) {
        return lines.stream().map(l -> unit(l).multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }
}
