package com.isp.purchasing;

import com.isp.common.web.BusinessException;
import com.isp.messaging.OutboxService;
import com.isp.purchasing.domain.BillStatus;
import com.isp.purchasing.domain.ProductBranchInfo;
import com.isp.purchasing.domain.ProductInfo;
import com.isp.purchasing.domain.PurchaseOrder;
import com.isp.purchasing.domain.SupplierBill;
import com.isp.purchasing.domain.SupplierPayment;
import com.isp.purchasing.repo.ProductBranchInfoRepository;
import com.isp.purchasing.repo.ProductInfoRepository;
import com.isp.purchasing.service.BranchClient;
import com.isp.purchasing.service.BranchClient.BranchInfo;
import com.isp.purchasing.service.PayableService;
import com.isp.purchasing.service.PayableService.Actor;
import com.isp.purchasing.service.PurchaseOrderService;
import com.isp.purchasing.service.SupplierService;
import com.isp.purchasing.web.Dtos.AgingRow;
import com.isp.purchasing.web.Dtos.BillRequest;
import com.isp.purchasing.web.Dtos.PayRequest;
import com.isp.purchasing.web.Dtos.PoLineRequest;
import com.isp.purchasing.web.Dtos.PoRequest;
import com.isp.purchasing.web.Dtos.ReceiveLineRequest;
import com.isp.purchasing.web.Dtos.ReceiveRequest;
import com.isp.purchasing.web.Dtos.SupplierRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** Accounts payable rules on real PostgreSQL: billing received goods, part payments, voids, aging, branches. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.purchasing.audit.Auditor.class, PayableService.class, PurchaseOrderService.class, SupplierService.class, PayableServiceIT.Config.class})
class PayableServiceIT {

    @TestConfiguration
    static class Config {
        @Bean com.isp.messaging.audit.AuditClient auditClient(OutboxService outbox, org.springframework.transaction.PlatformTransactionManager tm) { return new com.isp.messaging.audit.AuditClient(outbox, tm, "test"); }
        @Bean OutboxService outboxService(JdbcTemplate jdbc) { return new OutboxService(jdbc); }
        @Bean Clock clock() { return Clock.systemDefaultZone(); }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @MockBean BranchClient branches;
    @Autowired PayableService payables;
    @Autowired PurchaseOrderService orders;
    @Autowired SupplierService suppliers;
    @Autowired ProductInfoRepository products;
    @Autowired ProductBranchInfoRepository productBranches;

    final UUID north = UUID.randomUUID();
    final UUID main = UUID.randomUUID();
    UUID supplier;
    UUID product;

    Actor clerk = new Actor("u-clerk", "Clerk", north, false);
    Actor otherBranch = new Actor("u-other", "Other", main, false);
    Actor hq = new Actor("u-hq", "Head office", null, true);
    PurchaseOrderService.Actor poClerk = new PurchaseOrderService.Actor("u-clerk", "Clerk", north, false, false, false);
    PurchaseOrderService.Actor poManager = new PurchaseOrderService.Actor("u-mgr", "Manager", north, false, true, false);

    @BeforeEach
    void setUp() {
        when(branches.defaultCurrency()).thenReturn("USD");
        when(branches.branch(north)).thenReturn(new BranchInfo(north, "N", "North", "HTG", false, true));
        when(branches.rate(eq("HTG"), eq("USD"), any())).thenReturn(new BigDecimal("0.01"));   // 5,000 HTG = 50 USD
        when(branches.rate(eq("HTG"), eq("HTG"), any())).thenReturn(BigDecimal.ONE);
        when(branches.rate(eq("USD"), eq("USD"), any())).thenReturn(BigDecimal.ONE);
        supplier = suppliers.create(new SupplierRequest("Sup " + UUID.randomUUID(), null, null, null, null, null, null,
                "HTG", 45, null)).id();
        product = UUID.randomUUID();
        ProductInfo pi = new ProductInfo(product);
        pi.setSku("SKU-" + product.toString().substring(0, 6));
        pi.setName("Widget");
        pi.setPurchasePrice(new BigDecimal("50"));
        pi.setActive(true);
        products.save(pi);
        productBranches.save(new ProductBranchInfo(product, north));
    }

    /** An order of 10 at 500 HTG with {@code received} units received (value received = received x 500). */
    private PurchaseOrder receivedOrder(int received) {
        PurchaseOrder p = orders.create(new PoRequest(supplier, LocalDate.now().plusDays(7), null,
                List.of(new PoLineRequest(product, 10, new BigDecimal("500")))), poClerk);
        orders.submit(p.getId(), poClerk);
        orders.approve(p.getId(), null, poManager);
        orders.receive(p.getId(), new ReceiveRequest(null,
                List.of(new ReceiveLineRequest(p.getLines().get(0).getId(), received))), poClerk);
        return p;
    }

    private BillRequest bill(UUID poId, String invoiceNo, String subtotal) {
        return new BillRequest(poId, poId == null ? supplier : null, invoiceNo, null, LocalDate.now(), null,
                new BigDecimal(subtotal), BigDecimal.ZERO, null);
    }

    private PayRequest pay(String amount) {
        return new PayRequest(new BigDecimal(amount), "CASH", null, null);
    }

    @Test
    void dueDateComesFromSupplierTermsAndOrderMustHaveGoodsReceived() {
        PurchaseOrder p = receivedOrder(4);                                        // 2,000 HTG received
        SupplierBill b = payables.create(bill(p.getId(), "INV-1", "1500"), clerk);
        assertThat(b.getNumber()).startsWith("BL-");
        assertThat(b.getDueDate()).isEqualTo(LocalDate.now().plusDays(45));
        assertThat(b.getCurrency()).isEqualTo("HTG");
        assertThat(b.getReceivedValue()).isEqualByComparingTo("2000");
        assertThat(b.getStatus()).isEqualTo(BillStatus.OPEN);

        PurchaseOrder nothing = orders.create(new PoRequest(supplier, null, null,
                List.of(new PoLineRequest(product, 1, new BigDecimal("10")))), poClerk);
        assertThatThrownBy(() -> payables.create(bill(nothing.getId(), "INV-2", "10"), clerk))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void cannotBillMoreThanWasReceivedAndDuplicateInvoiceIsRefused() {
        PurchaseOrder p = receivedOrder(4);
        payables.create(bill(p.getId(), "INV-1", "1500"), clerk);
        assertThatThrownBy(() -> payables.create(bill(p.getId(), "INV-2", "600"), clerk))     // 1,500 + 600 > 2,000
                .isInstanceOf(BusinessException.class);
        payables.create(bill(p.getId(), "INV-2", "500"), clerk);                               // exactly the rest
        assertThatThrownBy(() -> payables.create(bill(null, "inv-1", "10"), clerk))           // same supplier invoice no.
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void partPaymentsNeverExceedWhatIsOwedAndCanBeVoided() {
        SupplierBill b = payables.create(bill(null, "INV-A", "1000"), clerk);
        SupplierPayment first = payables.pay(b.getId(), pay("400"), clerk);
        assertThat(b.getStatus()).isEqualTo(BillStatus.PARTIALLY_PAID);
        assertThat(b.outstanding()).isEqualByComparingTo("600");
        assertThatThrownBy(() -> payables.pay(b.getId(), pay("600.01"), clerk)).isInstanceOf(BusinessException.class);
        payables.pay(b.getId(), pay("600"), clerk);
        assertThat(b.getStatus()).isEqualTo(BillStatus.PAID);
        assertThatThrownBy(() -> payables.pay(b.getId(), pay("1"), clerk)).isInstanceOf(BusinessException.class);

        payables.voidPayment(first.getId(), "entered twice", clerk);
        assertThat(b.getStatus()).isEqualTo(BillStatus.PARTIALLY_PAID);
        assertThat(b.outstanding()).isEqualByComparingTo("400");
        assertThatThrownBy(() -> payables.voidPayment(first.getId(), "again", clerk)).isInstanceOf(BusinessException.class);
    }

    @Test
    void aBillWithPaymentsCannotBeVoidedUntilPaymentsAreVoided_andFreesTheInvoiceNumber() {
        SupplierBill b = payables.create(bill(null, "INV-V", "100"), clerk);
        SupplierPayment p = payables.pay(b.getId(), pay("100"), clerk);
        assertThatThrownBy(() -> payables.voidBill(b.getId(), "wrong", clerk)).isInstanceOf(BusinessException.class);
        payables.voidPayment(p.getId(), "wrong", clerk);
        payables.voidBill(b.getId(), "wrong supplier", clerk);
        assertThat(b.getStatus()).isEqualTo(BillStatus.VOID);
        assertThatThrownBy(() -> payables.pay(b.getId(), pay("1"), clerk)).isInstanceOf(BusinessException.class);
        payables.create(bill(null, "INV-V", "100"), clerk);                                   // number can be entered again
    }

    @Test
    void branchesAreIsolatedAndHeadOfficeOnlyViews() {
        SupplierBill b = payables.create(bill(null, "INV-B", "100"), clerk);
        assertThatThrownBy(() -> payables.get(b.getId(), main)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> payables.pay(b.getId(), pay("10"), otherBranch)).isInstanceOf(BusinessException.class);
        assertThat(payables.get(b.getId(), null).getId()).isEqualTo(b.getId());              // head office sees every branch
        assertThatThrownBy(() -> payables.pay(b.getId(), pay("10"), hq)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> payables.create(bill(null, "INV-C", "10"), hq)).isInstanceOf(BusinessException.class);
    }

    @Test
    void agingGroupsWhatIsOwedByDaysLateAndKeepsCurrenciesApart() {
        LocalDate today = LocalDate.now();
        payables.create(new BillRequest(null, supplier, "A-1", null, today.minusDays(100), today.minusDays(70),
                new BigDecimal("100"), null, null), clerk);                                    // 70 days late
        payables.create(new BillRequest(null, supplier, "A-2", "USD", today, today.plusDays(10),
                new BigDecimal("30"), null, null), clerk);                                      // not due, USD
        SupplierBill part = payables.create(new BillRequest(null, supplier, "A-3", null, today.minusDays(20),
                today.minusDays(5), new BigDecimal("200"), null, null), clerk);                 // 5 days late
        payables.pay(part.getId(), pay("50"), clerk);                                           // 150 left

        var aging = payables.aging(north, today);
        AgingRow htg = aging.totals().stream().filter(r -> r.currency().equals("HTG")).findFirst().orElseThrow();
        AgingRow usd = aging.totals().stream().filter(r -> r.currency().equals("USD")).findFirst().orElseThrow();
        assertThat(htg.days61to90()).isEqualByComparingTo("100");
        assertThat(htg.days1to30()).isEqualByComparingTo("150");
        assertThat(htg.total()).isEqualByComparingTo("250");
        assertThat(usd.notDue()).isEqualByComparingTo("30");
        assertThat(aging.suppliers()).hasSize(2);
        assertThat(payables.aging(main, today).totals()).isEmpty();
    }
}
