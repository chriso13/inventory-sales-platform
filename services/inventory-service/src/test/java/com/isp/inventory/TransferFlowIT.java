package com.isp.inventory;

import com.isp.common.web.BusinessException;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.domain.StockKey;
import com.isp.inventory.domain.StockTransfer;
import com.isp.inventory.domain.TransferStatus;
import com.isp.inventory.repo.StockItemRepository;
import com.isp.inventory.service.BranchClient;
import com.isp.inventory.service.StockLedger;
import com.isp.inventory.service.TransferService;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.StockLine;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Transfer workflow on real PostgreSQL: request, approve (stock leaves), receive (stock arrives), shortages. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.inventory.audit.Auditor.class, TransferService.class, StockLedger.class, TransferFlowIT.Config.class})
class TransferFlowIT {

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

    @MockBean BranchClient branchClient;
    @Autowired TransferService service;
    @Autowired StockItemRepository items;

    static final UUID SENDER = UUID.randomUUID();
    static final UUID RECEIVER = UUID.randomUUID();

    private UUID stocked(UUID branch, UUID product, String sku, int qty, String cost) {
        StockItem s = new StockItem(branch, product, sku, "Widget", true);
        if (qty > 0) {
            s.receive(qty, new BigDecimal(cost));
        }
        items.saveAndFlush(s);
        return product;
    }

    private int onHand(UUID branch, UUID product) {
        return items.findById(new StockKey(branch, product)).orElseThrow().getQuantityOnHand();
    }

    @Test
    void approvedStockLeavesTheSenderAndArrivesOnlyWhenReceived() {
        UUID p = UUID.randomUUID();
        stocked(SENDER, p, "T-" + p.toString().substring(0, 6), 10, "2.00");
        stocked(RECEIVER, p, "T-" + p.toString().substring(0, 6), 0, "0");

        StockTransfer t = service.request(SENDER, RECEIVER, null, List.of(new StockLine(p, 4)), "alice");
        assertThat(t.getStatus()).isEqualTo(TransferStatus.REQUESTED);
        assertThat(onHand(SENDER, p)).isEqualTo(10);          // nothing moves before approval

        service.approve(t.getId(), SENDER, "boss");
        items.flush();
        assertThat(onHand(SENDER, p)).isEqualTo(6);
        assertThat(onHand(RECEIVER, p)).isZero();             // in transit

        service.receive(t.getId(), RECEIVER, null, "bob");
        items.flush();
        assertThat(onHand(RECEIVER, p)).isEqualTo(4);
        assertThat(items.findById(new StockKey(RECEIVER, p)).orElseThrow().getAverageCost())
                .isEqualByComparingTo("2.00");               // keeps the sender's cost
    }

    @Test
    void shortageOnReceiptIsRecorded() {
        UUID p = UUID.randomUUID();
        stocked(SENDER, p, "S-" + p.toString().substring(0, 6), 10, "1.00");
        stocked(RECEIVER, p, "S-" + p.toString().substring(0, 6), 0, "0");
        StockTransfer t = service.request(SENDER, RECEIVER, null, List.of(new StockLine(p, 5)), "a");
        service.approve(t.getId(), SENDER, "m");

        StockTransfer done = service.receive(t.getId(), RECEIVER, Map.of(p, 3), "b");

        assertThat(done.getLines().get(0).getReceivedQuantity()).isEqualTo(3);
        assertThat(onHand(RECEIVER, p)).isEqualTo(3);
    }

    @Test
    void rejectedOrCancelledTransferNeverMovesStock() {
        UUID p = UUID.randomUUID();
        stocked(SENDER, p, "R-" + p.toString().substring(0, 6), 10, "1.00");
        StockTransfer t = service.request(SENDER, RECEIVER, null, List.of(new StockLine(p, 5)), "a");
        service.reject(t.getId(), SENDER, "not now", "m");
        assertThat(onHand(SENDER, p)).isEqualTo(10);
        assertThatThrownBy(() -> service.approve(t.getId(), SENDER, "m")).isInstanceOf(BusinessException.class);
    }

    @Test
    void onlyTheRightBranchCanActAndStateIsEnforced() {
        UUID p = UUID.randomUUID();
        stocked(SENDER, p, "O-" + p.toString().substring(0, 6), 10, "1.00");
        stocked(RECEIVER, p, "O-" + p.toString().substring(0, 6), 0, "0");
        StockTransfer t = service.request(SENDER, RECEIVER, null, List.of(new StockLine(p, 2)), "a");

        assertThatThrownBy(() -> service.approve(t.getId(), RECEIVER, "x")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.receive(t.getId(), RECEIVER, null, "x"))      // not approved yet
                .isInstanceOf(BusinessException.class);
        service.approve(t.getId(), SENDER, "m");
        assertThatThrownBy(() -> service.receive(t.getId(), SENDER, null, "x")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.cancel(t.getId(), SENDER)).isInstanceOf(BusinessException.class);
    }

    @Test
    void cannotRequestMoreThanAvailableOrToTheSameBranch() {
        UUID p = UUID.randomUUID();
        stocked(SENDER, p, "Q-" + p.toString().substring(0, 6), 3, "1.00");
        assertThatThrownBy(() -> service.request(SENDER, RECEIVER, null, List.of(new StockLine(p, 4)), "a"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.request(SENDER, SENDER, null, List.of(new StockLine(p, 1)), "a"))
                .isInstanceOf(BusinessException.class);
    }
}
