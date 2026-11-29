package com.isp.purchasing;

import com.isp.common.web.BusinessException;
import com.isp.messaging.OutboxService;
import com.isp.purchasing.domain.PoStatus;
import com.isp.purchasing.domain.ProductBranchInfo;
import com.isp.purchasing.domain.ProductInfo;
import com.isp.purchasing.domain.PurchaseOrder;
import com.isp.purchasing.repo.ProductBranchInfoRepository;
import com.isp.purchasing.repo.ProductInfoRepository;
import com.isp.purchasing.service.BranchClient;
import com.isp.purchasing.service.BranchClient.BranchInfo;
import com.isp.purchasing.service.PurchaseOrderService;
import com.isp.purchasing.service.PurchaseOrderService.Actor;
import com.isp.purchasing.service.SupplierService;
import com.isp.purchasing.web.Dtos.PoLineRequest;
import com.isp.purchasing.web.Dtos.PoRequest;
import com.isp.purchasing.web.Dtos.PolicyRequest;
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

/** Purchase order rules on real PostgreSQL: tiered approval, who may approve, receiving, currencies. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.purchasing.audit.Auditor.class, PurchaseOrderService.class, SupplierService.class, PurchaseOrderServiceIT.Config.class})
class PurchaseOrderServiceIT {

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
    @Autowired PurchaseOrderService orders;
    @Autowired SupplierService suppliers;
    @Autowired ProductInfoRepository products;
    @Autowired ProductBranchInfoRepository productBranches;

    final UUID north = UUID.randomUUID();
    final UUID main = UUID.randomUUID();
    UUID supplier;
    UUID product;

    // creator, a manager of the same branch, a head office approver, someone from another branch
    Actor clerk = new Actor("u-clerk", "Clerk", north, false, false, false);
    Actor manager = new Actor("u-mgr", "Manager", north, false, true, false);
    Actor hq = new Actor("u-hq", "Head office", null, true, true, true);
    Actor otherBranchManager = new Actor("u-other", "Other", main, false, true, false);

    @BeforeEach
    void setUp() {
        when(branches.defaultCurrency()).thenReturn("USD");
        when(branches.branch(north)).thenReturn(new BranchInfo(north, "N", "North", "HTG", false, true));
        when(branches.rate(eq("HTG"), eq("USD"), any())).thenReturn(new BigDecimal("0.01"));
        when(branches.rate(eq("USD"), eq("USD"), any())).thenReturn(BigDecimal.ONE);
        when(branches.rate(eq("HTG"), eq("HTG"), any())).thenReturn(BigDecimal.ONE);
        supplier = suppliers.create(new SupplierRequest("Sup " + UUID.randomUUID(), null, null, null, null, null, null,
                null, 30, null)).id();
        product = UUID.randomUUID();
        ProductInfo pi = new ProductInfo(product);
        pi.setSku("SKU-" + product.toString().substring(0, 6));
        pi.setName("Widget");
        pi.setPurchasePrice(new BigDecimal("50"));
        pi.setActive(true);
        products.save(pi);
        productBranches.save(new ProductBranchInfo(product, north));
    }

    private PoRequest request(int qty, String cost) {
        return new PoRequest(supplier, LocalDate.now().plusDays(7), null,
                List.of(new PoLineRequest(product, qty, cost == null ? null : new BigDecimal(cost))));
    }

    @Test
    void smallOrderNeedsOnlyTheBranchManager() {
        PurchaseOrder p = orders.create(request(10, "500"), clerk);        // 5,000 HTG = 50 USD
        assertThat(p.getStatus()).isEqualTo(PoStatus.DRAFT);
        assertThat(p.getCurrency()).isEqualTo("HTG");
        assertThat(p.getNumber()).startsWith("PO-");
        orders.submit(p.getId(), clerk);
        assertThat(p.getApprovalSteps()).isEqualTo("BRANCH");
        assertThat(p.getTotalConverted()).isEqualByComparingTo("50.00");
        orders.approve(p.getId(), "ok", manager);
        assertThat(p.getStatus()).isEqualTo(PoStatus.APPROVED);
    }

    @Test
    void midOrderNeedsBranchThenHeadOffice_andLargeOnlyHeadOffice() {
        PurchaseOrder mid = orders.create(request(100, "500"), clerk);      // 50,000 HTG = 500 USD? below 1,000
        orders.submit(mid.getId(), clerk);
        assertThat(mid.getApprovalSteps()).isEqualTo("BRANCH");

        PurchaseOrder two = orders.create(request(300, "1000"), clerk);     // 300,000 HTG = 3,000 USD
        orders.submit(two.getId(), clerk);
        assertThat(two.getApprovalSteps()).isEqualTo("BRANCH,HEAD_OFFICE");
        orders.approve(two.getId(), null, manager);
        assertThat(two.getStatus()).isEqualTo(PoStatus.PENDING_APPROVAL);
        assertThat(two.currentStep()).isEqualTo("HEAD_OFFICE");
        assertThatThrownBy(() -> orders.approve(two.getId(), null, manager)).isInstanceOf(BusinessException.class);
        orders.approve(two.getId(), "ok", hq);
        assertThat(two.getStatus()).isEqualTo(PoStatus.APPROVED);

        PurchaseOrder big = orders.create(request(2000, "1000"), clerk);    // 2,000,000 HTG = 20,000 USD
        orders.submit(big.getId(), clerk);
        assertThat(big.getApprovalSteps()).isEqualTo("HEAD_OFFICE");
        assertThatThrownBy(() -> orders.approve(big.getId(), null, manager)).isInstanceOf(BusinessException.class);
        orders.approve(big.getId(), null, hq);
        assertThat(big.getStatus()).isEqualTo(PoStatus.APPROVED);
    }

    @Test
    void approverRules() {
        PurchaseOrder p = orders.create(request(1, "100"), manager);
        orders.submit(p.getId(), manager);
        assertThatThrownBy(() -> orders.approve(p.getId(), null, manager)).isInstanceOf(BusinessException.class); // own order
        assertThatThrownBy(() -> orders.approve(p.getId(), null, otherBranchManager)).isInstanceOf(BusinessException.class);
        orders.updatePolicy(new PolicyRequest(new BigDecimal("1000"), new BigDecimal("10000"), true), hq);
        orders.approve(p.getId(), null, manager);                           // allowed once self-approval is switched on
        assertThat(p.getStatus()).isEqualTo(PoStatus.APPROVED);
        orders.updatePolicy(new PolicyRequest(new BigDecimal("1000"), new BigDecimal("10000"), false), hq);
    }

    @Test
    void rejectNeedsAReasonAndTheOrderCanBeCorrectedAndResent() {
        PurchaseOrder p = orders.create(request(1, "100"), clerk);
        orders.submit(p.getId(), clerk);
        assertThatThrownBy(() -> orders.reject(p.getId(), " ", manager)).isInstanceOf(BusinessException.class);
        orders.reject(p.getId(), "too expensive", manager);
        assertThat(p.getStatus()).isEqualTo(PoStatus.REJECTED);
        orders.update(p.getId(), request(1, "80"), clerk);
        assertThat(p.getStatus()).isEqualTo(PoStatus.DRAFT);
        orders.submit(p.getId(), clerk);
        assertThat(p.getApprovals()).hasSize(1);
    }

    @Test
    void receivingIsPartialNeverOverAndConvertsTheCost() {
        PurchaseOrder p = orders.create(request(10, "500"), clerk);         // ordered in HTG
        orders.submit(p.getId(), clerk);
        orders.approve(p.getId(), null, manager);
        when(branches.branch(north)).thenReturn(new BranchInfo(north, "N", "North", "USD", false, true)); // stock in USD
        when(branches.rate(eq("HTG"), eq("USD"), any())).thenReturn(new BigDecimal("0.008"));
        UUID line = p.getLines().get(0).getId();

        var r1 = orders.receive(p.getId(), new ReceiveRequest(null, List.of(new ReceiveLineRequest(line, 4))), clerk);
        assertThat(p.getStatus()).isEqualTo(PoStatus.PARTIALLY_RECEIVED);
        assertThat(r1.getLines().get(0).getUnitCostBranch()).isEqualByComparingTo("4.0000");   // 500 * 0.008
        assertThatThrownBy(() -> orders.receive(p.getId(),
                new ReceiveRequest(null, List.of(new ReceiveLineRequest(line, 7))), clerk))
                .isInstanceOf(BusinessException.class);
        orders.receive(p.getId(), new ReceiveRequest(null, List.of(new ReceiveLineRequest(line, 6))), clerk);
        assertThat(p.getStatus()).isEqualTo(PoStatus.RECEIVED);
        assertThatThrownBy(() -> orders.cancel(p.getId(), clerk)).isInstanceOf(BusinessException.class);
    }

    @Test
    void closeAndBranchIsolationAndProductRules() {
        PurchaseOrder p = orders.create(request(10, "10"), clerk);
        orders.submit(p.getId(), clerk);
        orders.approve(p.getId(), null, manager);
        UUID line = p.getLines().get(0).getId();
        orders.receive(p.getId(), new ReceiveRequest(null, List.of(new ReceiveLineRequest(line, 3))), clerk);
        orders.close(p.getId(), clerk);
        assertThat(p.getStatus()).isEqualTo(PoStatus.CLOSED);

        // another branch cannot see or touch it; a product the branch does not carry cannot be ordered
        Actor main1 = new Actor("u-m", "M", main, false, false, false);
        assertThatThrownBy(() -> orders.receive(p.getId(), new ReceiveRequest(null, List.of()), main1))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orders.get(p.getId(), main)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orders.create(request(1, "1"), main1)).isInstanceOf(BusinessException.class);
        // head office in All branches mode cannot create (no working branch)
        assertThatThrownBy(() -> orders.create(request(1, "1"), hq)).isInstanceOf(BusinessException.class);
    }
}
