package com.isp.inventory;

import com.isp.inventory.domain.ReservationStatus;
import com.isp.inventory.domain.StockItem;
import com.isp.inventory.domain.StockKey;
import com.isp.inventory.repo.ReservationRepository;
import com.isp.inventory.repo.StockItemRepository;
import com.isp.inventory.repo.StockMovementRepository;
import com.isp.inventory.service.ReservationService;
import com.isp.inventory.service.StockLedger;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.StockLine;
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

/** Inventory consistency tests on real PostgreSQL: reserve / commit / release / idempotency / no overselling. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({ReservationService.class, StockLedger.class, ReservationFlowIT.Config.class})
class ReservationFlowIT {

    @TestConfiguration
    static class Config {
        @Bean
        OutboxService outboxService(JdbcTemplate jdbc) {
            return new OutboxService(jdbc);
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    static final UUID BRANCH = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    static final UUID OTHER_BRANCH = UUID.randomUUID();

    @Autowired ReservationService service;
    @Autowired StockItemRepository items;
    @Autowired StockMovementRepository movements;
    @Autowired ReservationRepository reservations;
    @Autowired JdbcTemplate jdbc;

    private StockItem stocked(int qty, String cost) {
        StockItem s = new StockItem(BRANCH, UUID.randomUUID(), "SKU-" + UUID.randomUUID().toString().substring(0, 8), "Widget", true);
        s.receive(qty, new BigDecimal(cost));
        return items.saveAndFlush(s);
    }

    private long events(String type) {
        return jdbc.queryForObject("select count(*) from outbox_events where event_type = ?", Long.class, type);
    }

    @Test
    void reserveThenCommitDeductsStockAndReportsCost() {
        StockItem s = stocked(10, "2.50");
        UUID saleId = UUID.randomUUID();

        service.reserve(saleId, BRANCH, List.of(new StockLine(s.getProductId(), 4)));
        items.flush();
        assertThat(items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow().available()).isEqualTo(6);

        service.commit(saleId);
        items.flush();
        StockItem after = items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow();
        assertThat(after.getQuantityOnHand()).isEqualTo(6);
        assertThat(after.getReservedQuantity()).isZero();
        assertThat(reservations.findBySaleId(saleId).orElseThrow().getStatus()).isEqualTo(ReservationStatus.COMMITTED);
        assertThat(events("StockReserved")).isEqualTo(1);
        assertThat(events("StockCommitted")).isEqualTo(1);
    }

    @Test
    void insufficientStockIsRejectedWithoutChangingAnything() {
        StockItem s = stocked(3, "1.00");
        UUID saleId = UUID.randomUUID();

        service.reserve(saleId, BRANCH, List.of(new StockLine(s.getProductId(), 5)));
        items.flush();

        assertThat(items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow().getReservedQuantity()).isZero();
        assertThat(reservations.existsBySaleId(saleId)).isFalse();
        assertThat(events("StockReservationFailed")).isEqualTo(1);
    }

    @Test
    void secondSaleCannotReserveStockHeldByTheFirst() {
        StockItem s = stocked(5, "1.00");
        service.reserve(UUID.randomUUID(), BRANCH, List.of(new StockLine(s.getProductId(), 4)));
        UUID second = UUID.randomUUID();

        service.reserve(second, BRANCH, List.of(new StockLine(s.getProductId(), 2)));

        assertThat(reservations.existsBySaleId(second)).isFalse();
    }

    @Test
    void duplicateReserveCommandIsIdempotent() {
        StockItem s = stocked(10, "1.00");
        UUID saleId = UUID.randomUUID();
        List<StockLine> lines = List.of(new StockLine(s.getProductId(), 3));

        service.reserve(saleId, BRANCH, lines);
        service.reserve(saleId, BRANCH, lines);
        items.flush();

        assertThat(items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow().getReservedQuantity()).isEqualTo(3);
    }

    @Test
    void releaseFreesTheReservedStock() {
        StockItem s = stocked(10, "1.00");
        UUID saleId = UUID.randomUUID();
        service.reserve(saleId, BRANCH, List.of(new StockLine(s.getProductId(), 6)));

        service.release(saleId);
        items.flush();

        StockItem after = items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow();
        assertThat(after.getReservedQuantity()).isZero();
        assertThat(after.getQuantityOnHand()).isEqualTo(10);
        assertThat(events("StockReleased")).isEqualTo(1);
    }

    @Test
    void commitAfterReleaseFailsAndDoesNotDeductStock() {
        StockItem s = stocked(10, "1.00");
        UUID saleId = UUID.randomUUID();
        service.reserve(saleId, BRANCH, List.of(new StockLine(s.getProductId(), 2)));
        service.release(saleId);

        service.commit(saleId);
        items.flush();

        assertThat(items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow().getQuantityOnHand()).isEqualTo(10);
        assertThat(events("StockCommitFailed")).isEqualTo(1);
    }

    @Test
    void duplicateCommitDeductsOnlyOnce() {
        StockItem s = stocked(10, "1.00");
        UUID saleId = UUID.randomUUID();
        service.reserve(saleId, BRANCH, List.of(new StockLine(s.getProductId(), 2)));

        service.commit(saleId);
        service.commit(saleId);
        items.flush();

        assertThat(items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow().getQuantityOnHand()).isEqualTo(8);
    }

    @Test
    void reservationOnlySeesStockOfItsOwnBranch() {
        StockItem s = stocked(10, "1.00");
        UUID saleId = UUID.randomUUID();

        service.reserve(saleId, OTHER_BRANCH, List.of(new StockLine(s.getProductId(), 1)));
        items.flush();

        assertThat(reservations.findBySaleId(saleId)).isEmpty();
        assertThat(events("StockReservationFailed")).isGreaterThanOrEqualTo(1);
        assertThat(items.findById(new StockKey(BRANCH, s.getProductId())).orElseThrow().getReservedQuantity()).isZero();
    }

    @Test
    void unassignedProductCannotBeReserved() {
        StockItem s = stocked(10, "1.00");
        s.setAssigned(false);
        items.saveAndFlush(s);
        UUID saleId = UUID.randomUUID();

        service.reserve(saleId, BRANCH, List.of(new StockLine(s.getProductId(), 1)));

        assertThat(reservations.findBySaleId(saleId)).isEmpty();
    }
}
