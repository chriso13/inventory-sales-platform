package com.isp.sales;

import com.isp.sales.domain.Sale;
import com.isp.sales.domain.SaleLine;
import com.isp.sales.domain.SaleStatus;
import com.isp.sales.repo.SaleRepository;
import com.isp.sales.service.SaleSagaService;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.CostedLine;
import com.isp.messaging.events.Contracts.Shortage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The sale state machine on real PostgreSQL: happy path, check payments, failures, duplicates, late events. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.sales.audit.Auditor.class, SaleSagaService.class, SaleSagaIT.Config.class})
class SaleSagaIT {

    @TestConfiguration
    static class Config {
        @Bean com.isp.messaging.audit.AuditClient auditClient(OutboxService outbox, org.springframework.transaction.PlatformTransactionManager tm) { return new com.isp.messaging.audit.AuditClient(outbox, tm, "test"); }
        @Bean
        OutboxService outboxService(JdbcTemplate jdbc) {
            return new OutboxService(jdbc);
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired SaleSagaService saga;
    @Autowired SaleRepository sales;
    @Autowired JdbcTemplate jdbc;

    private final UUID productId = UUID.randomUUID();

    private Sale newSale() {
        Sale s = new Sale();
        s.setBranchId(java.util.UUID.fromString("00000000-0000-0000-0000-0000000000b1"));
        s.setSaleNumber("T-" + s.getId().toString().substring(0, 8));
        s.setSubtotal(new BigDecimal("20.00"));
        s.setDiscountAmount(BigDecimal.ZERO);
        s.setTaxAmount(BigDecimal.ZERO);
        s.setTotal(new BigDecimal("20.00"));
        s.setCashierId("cashier-1");
        SaleLine l = new SaleLine();
        l.setProductId(productId);
        l.setSku("SKU");
        l.setProductName("Widget");
        l.setQuantity(2);
        l.setUnitPrice(new BigDecimal("10.00"));
        l.setLineTotal(new BigDecimal("20.00"));
        s.addLine(l);
        return sales.saveAndFlush(s);
    }

    private Sale reload(UUID id) {
        sales.flush();
        return sales.findById(id).orElseThrow();
    }

    private long events(UUID saleId, String type) {
        return jdbc.queryForObject("select count(*) from outbox_events where event_type = ? and event_key = ?",
                Long.class, type, saleId.toString());
    }

    private List<CostedLine> cost() {
        return List.of(new CostedLine(productId, 2, new BigDecimal("4.0000")));
    }

    @Test
    void cashSaleCompletesAfterReserveThenPayThenCommit() {
        Sale s = newSale();
        saga.onStockReserved(s.getId());
        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.AWAITING_PAYMENT);
        assertThat(events(s.getId(), "SaleAwaitingPayment")).isEqualTo(1);

        saga.onPaymentCompleted(s.getId());
        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.PAID);
        assertThat(events(s.getId(), "StockCommitRequested")).isEqualTo(1);

        saga.onStockCommitted(s.getId(), cost());
        Sale done = reload(s.getId());
        assertThat(done.getStatus()).isEqualTo(SaleStatus.COMPLETED);
        assertThat(done.getLines().get(0).getUnitCost()).isEqualByComparingTo("4.0000");   // COGS captured
        assertThat(events(s.getId(), "SaleCompleted")).isEqualTo(1);
    }

    @Test
    void checkPaymentCommitsStockFirstAndCompletesWhenCleared() {
        Sale s = newSale();
        saga.onStockReserved(s.getId());

        saga.onPaymentAwaitingClearance(s.getId());
        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.AWAITING_CLEARANCE);
        assertThat(events(s.getId(), "StockCommitRequested")).isEqualTo(1);

        saga.onStockCommitted(s.getId(), cost());
        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.AWAITING_CLEARANCE);   // not paid yet
        assertThat(events(s.getId(), "SaleCompleted")).isZero();

        saga.onPaymentCompleted(s.getId());                                                    // check cleared
        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.COMPLETED);
        assertThat(events(s.getId(), "StockCommitRequested")).isEqualTo(1);                   // not requested twice
        assertThat(events(s.getId(), "SaleCompleted")).isEqualTo(1);
    }

    @Test
    void shortageFailsTheSaleWithAReason() {
        Sale s = newSale();
        saga.onStockReservationFailed(s.getId(), List.of(new Shortage(productId, 2, 1)));
        Sale failed = reload(s.getId());
        assertThat(failed.getStatus()).isEqualTo(SaleStatus.STOCK_FAILED);
        assertThat(failed.getFailureReason()).contains("requested 2").contains("available 1");
    }

    @Test
    void duplicateEventsDoNotRepeatSideEffects() {
        Sale s = newSale();
        saga.onStockReserved(s.getId());
        saga.onStockReserved(s.getId());
        saga.onPaymentCompleted(s.getId());
        saga.onPaymentCompleted(s.getId());
        saga.onStockCommitted(s.getId(), cost());
        saga.onStockCommitted(s.getId(), cost());

        assertThat(events(s.getId(), "SaleAwaitingPayment")).isEqualTo(1);
        assertThat(events(s.getId(), "StockCommitRequested")).isEqualTo(1);
        assertThat(events(s.getId(), "SaleCompleted")).isEqualTo(1);
    }

    @Test
    void cancelledSaleAsksInventoryToReleaseStock() {
        Sale s = newSale();
        saga.onStockReserved(s.getId());
        saga.cancel(reload(s.getId()), "Customer changed mind");

        Sale cancelled = reload(s.getId());
        assertThat(cancelled.getStatus()).isEqualTo(SaleStatus.CANCELLED);
        assertThat(events(s.getId(), "StockReleaseRequested")).isEqualTo(1);
        assertThat(events(s.getId(), "SaleCancelled")).isEqualTo(1);
    }

    @Test
    void reservationArrivingAfterCancellationIsReleasedAgain() {
        Sale s = newSale();
        saga.cancel(reload(s.getId()), "Cancelled quickly");        // reply from inventory still in flight

        saga.onStockReserved(s.getId());

        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.CANCELLED);
        assertThat(events(s.getId(), "StockReleaseRequested")).isEqualTo(2);
    }

    @Test
    void expiredReservationExpiresTheUnpaidSale() {
        Sale s = newSale();
        saga.onStockReserved(s.getId());
        saga.onReservationExpired(s.getId());
        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.EXPIRED);
    }

    @Test
    void commitFailureAfterPaymentIsFlaggedForRefund() {
        Sale s = newSale();
        saga.onStockReserved(s.getId());
        saga.onPaymentCompleted(s.getId());
        saga.onStockCommitFailed(s.getId(), "RESERVATION_EXPIRED");
        assertThat(reload(s.getId()).getStatus()).isEqualTo(SaleStatus.COMMIT_FAILED);
    }
}
