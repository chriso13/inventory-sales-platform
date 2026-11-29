package com.isp.sales;

import com.isp.common.web.BusinessException;
import com.isp.sales.domain.ReturnStatus;
import com.isp.sales.domain.Sale;
import com.isp.sales.domain.SaleLine;
import com.isp.sales.domain.SaleStatus;
import com.isp.sales.repo.SaleRepository;
import com.isp.sales.repo.SaleReturnRepository;
import com.isp.sales.service.SaleReturnService;
import com.isp.sales.web.Dtos.ItemRequest;
import com.isp.sales.web.Dtos.ReturnDto;
import com.isp.sales.web.Dtos.ReturnRequest;
import com.isp.messaging.OutboxService;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.sales.audit.Auditor.class, SaleReturnService.class, SaleReturnIT.Config.class})
class SaleReturnIT {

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

    @Autowired SaleReturnService service;
    @Autowired SaleRepository sales;
    @Autowired SaleReturnRepository returns;
    @Autowired JdbcTemplate jdbc;

    private final UUID productId = UUID.randomUUID();

    /** 3 units at 10.00 = 30.00 subtotal, 3.00 discount, 10% tax (2.70) => total 29.70. */
    private Sale completedSale() {
        Sale s = new Sale();
        s.setBranchId(java.util.UUID.fromString("00000000-0000-0000-0000-0000000000b1"));
        s.setSaleNumber("R-" + s.getId().toString().substring(0, 8));
        s.setStatus(SaleStatus.COMPLETED);
        s.setSubtotal(new BigDecimal("30.00"));
        s.setDiscountAmount(new BigDecimal("3.00"));
        s.setTaxAmount(new BigDecimal("2.70"));
        s.setTotal(new BigDecimal("29.70"));
        s.setCashierId("c1");
        SaleLine l = new SaleLine();
        l.setProductId(productId);
        l.setSku("SKU");
        l.setProductName("Widget");
        l.setQuantity(3);
        l.setUnitPrice(new BigDecimal("10.00"));
        l.setLineTotal(new BigDecimal("30.00"));
        s.addLine(l);
        return sales.saveAndFlush(s);
    }

    private ReturnRequest request(int qty) {
        return new ReturnRequest(List.of(new ItemRequest(productId, qty)), "Customer changed mind");
    }

    private long events(UUID saleId, String type) {
        return jdbc.queryForObject("select count(*) from outbox_events where event_type = ? and event_key = ?",
                Long.class, type, saleId.toString());
    }

    @Test
    void partialReturnRefundsTheProportionalAmountAndRestocks() {
        Sale s = completedSale();

        ReturnDto r = service.create(s.getId(), request(1), "u1", "Manager", null);

        assertThat(r.amount()).isEqualByComparingTo("9.90");               // 10.00 x 29.70 / 30.00
        assertThat(r.status()).isEqualTo(ReturnStatus.REFUND_PENDING);
        assertThat(sales.findById(s.getId()).orElseThrow().getLines().get(0).getReturnedQuantity()).isEqualTo(1);
        assertThat(events(s.getId(), "StockReturnRequested")).isEqualTo(1);
        assertThat(events(s.getId(), "RefundRequested")).isEqualTo(1);
    }

    @Test
    void returningTheRestRefundsExactlyTheBalance() {
        Sale s = completedSale();
        service.create(s.getId(), request(1), "u1", "Manager", null);

        ReturnDto last = service.create(s.getId(), request(2), "u1", "Manager", null);

        assertThat(last.amount()).isEqualByComparingTo("19.80");           // 29.70 - 9.90
        assertThat(sales.findById(s.getId()).orElseThrow().getRefundedAmount()).isEqualByComparingTo("29.70");
    }

    @Test
    void cannotReturnMoreThanWasSold() {
        Sale s = completedSale();
        service.create(s.getId(), request(2), "u1", "Manager", null);

        assertThatThrownBy(() -> service.create(s.getId(), request(2), "u1", "Manager", null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void onlyCompletedSalesCanBeReturned() {
        Sale s = completedSale();
        s.setStatus(SaleStatus.AWAITING_CLEARANCE);
        sales.saveAndFlush(s);

        assertThatThrownBy(() -> service.create(s.getId(), request(1), "u1", "Manager", null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void productNotInTheSaleIsRejected() {
        Sale s = completedSale();
        ReturnRequest bad = new ReturnRequest(List.of(new ItemRequest(UUID.randomUUID(), 1)), "x");
        assertThatThrownBy(() -> service.create(s.getId(), bad, "u1", "Manager", null)).isInstanceOf(BusinessException.class);
    }

    @Test
    void refundResultsUpdateTheReturn() {
        Sale s = completedSale();
        ReturnDto ok = service.create(s.getId(), request(1), "u1", "Manager", null);
        ReturnDto bad = service.create(s.getId(), request(1), "u1", "Manager", null);

        service.onRefundCompleted(ok.id());
        service.onRefundCompleted(ok.id());                                 // duplicate event
        service.onRefundFailed(bad.id(), "Only 5.00 is refundable");

        assertThat(returns.findById(ok.id()).orElseThrow().getStatus()).isEqualTo(ReturnStatus.REFUNDED);
        var failed = returns.findById(bad.id()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(ReturnStatus.REFUND_FAILED);
        assertThat(failed.getFailureReason()).contains("refundable");
    }
}
