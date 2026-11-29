package com.isp.payment;

import com.isp.common.web.BusinessException;
import com.isp.messaging.OutboxService;
import com.isp.payment.domain.MovementType;
import com.isp.payment.domain.Payment;
import com.isp.payment.domain.PaymentMethod;
import com.isp.payment.domain.RegisterShift;
import com.isp.payment.domain.ShiftStatus;
import com.isp.payment.gateway.MockCardGateway;
import com.isp.payment.service.CashRegisterService;
import com.isp.payment.service.CashRegisterService.Actor;
import com.isp.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cash register rules on real PostgreSQL: shifts, tagged cash, expected cash, variance, review, branches. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.payment.audit.Auditor.class, CashRegisterService.class, PaymentService.class, MockCardGateway.class, CashRegisterIT.Config.class})
class CashRegisterIT {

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

    static final UUID MAIN = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    static final UUID REGISTER_1 = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    @Autowired CashRegisterService cash;
    @Autowired PaymentService payments;
    @Autowired JdbcTemplate jdbc;

    Actor ana = new Actor("u-ana", "Ana", MAIN, false);
    Actor ben = new Actor("u-ben", "Ben", MAIN, false);
    Actor boss = new Actor("u-boss", "Boss", MAIN, true);
    Actor elsewhere = new Actor("u-else", "Else", UUID.randomUUID(), true);

    @BeforeEach
    void reset() {
        jdbc.update("update register_settings set require_shift_for_cash = false, variance_tolerance = 5.00");
        jdbc.update("update register_shifts set status = 'CLOSED' where status = 'OPEN'");
    }

    private UUID sale(String total) {
        UUID saleId = UUID.randomUUID();
        payments.openAccount(saleId, "S-T-" + saleId.toString().substring(0, 6), null, new BigDecimal(total), null);
        return saleId;
    }

    private Payment cashSale(String userId, String amount) {
        return payments.create(sale(amount), PaymentMethod.CASH, new BigDecimal(amount), null, null, null, null, null,
                userId, userId).payment();
    }

    @Test
    void oneOpenShiftPerCashierAndPerRegister() {
        RegisterShift s = cash.open(REGISTER_1, new BigDecimal("200"), ana);
        assertThat(s.getNumber()).startsWith("SH-");
        assertThat(s.getStatus()).isEqualTo(ShiftStatus.OPEN);
        assertThatThrownBy(() -> cash.open(REGISTER_1, new BigDecimal("50"), ana)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cash.open(REGISTER_1, new BigDecimal("50"), ben)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cash.open(REGISTER_1, new BigDecimal("50"), elsewhere)).isInstanceOf(BusinessException.class);
    }

    @Test
    void expectedCashIsFloatPlusCashSalesMinusRefundsPlusPaidInMinusPaidOut() {
        RegisterShift s = cash.open(REGISTER_1, new BigDecimal("200.00"), ana);
        Payment p = cashSale("u-ana", "100.00");
        cashSale("u-ben", "40.00");                                  // Ben has no shift: not on Ana's drawer
        payments.refund(p.getId(), new BigDecimal("30.00"), "wrong size", "u-ana");
        cash.addMovement(s.getId(), MovementType.PAID_IN, new BigDecimal("50.00"), "change from bank", ana);
        cash.addMovement(s.getId(), MovementType.PAID_OUT, new BigDecimal("20.00"), "bank drop", ana);

        var t = cash.totals(s);
        assertThat(t.cashSales()).isEqualByComparingTo("100.00");
        assertThat(t.cashRefunds()).isEqualByComparingTo("30.00");
        assertThat(t.paidIn()).isEqualByComparingTo("50.00");
        assertThat(t.paidOut()).isEqualByComparingTo("20.00");
        assertThat(t.expected()).isEqualByComparingTo("300.00");     // 200 + 100 - 30 + 50 - 20
    }

    @Test
    void closingWorksOutTheVarianceAndFlagsBigOnesForReview() {
        RegisterShift s = cash.open(REGISTER_1, new BigDecimal("100.00"), ana);
        cashSale("u-ana", "50.00");                                  // expected 150
        RegisterShift closed = cash.close(s.getId(), new BigDecimal("146.00"), "short a little", ana);
        assertThat(closed.getStatus()).isEqualTo(ShiftStatus.CLOSED);
        assertThat(closed.getExpectedCash()).isEqualByComparingTo("150.00");
        assertThat(closed.getVariance()).isEqualByComparingTo("-4.00");
        assertThat(closed.isReviewRequired()).isFalse();             // within the 5.00 tolerance

        RegisterShift s2 = cash.open(REGISTER_1, new BigDecimal("100.00"), ana);
        RegisterShift big = cash.close(s2.getId(), new BigDecimal("90.00"), null, ana);
        assertThat(big.getVariance()).isEqualByComparingTo("-10.00");
        assertThat(big.isReviewRequired()).isTrue();
        assertThatThrownBy(() -> cash.review(big.getId(), "x", elsewhere)).isInstanceOf(BusinessException.class);
        cash.review(big.getId(), "counted again, confirmed", boss);
        assertThat(big.getReviewedAt()).isNotNull();
        assertThatThrownBy(() -> cash.review(big.getId(), "again", boss)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cash.review(closed.getId(), "no need", boss)).isInstanceOf(BusinessException.class);
    }

    @Test
    void cannotTakeOutMoreThanTheDrawerShouldHoldOrTouchAClosedShift() {
        RegisterShift s = cash.open(REGISTER_1, new BigDecimal("100.00"), ana);
        assertThatThrownBy(() -> cash.addMovement(s.getId(), MovementType.PAID_OUT, new BigDecimal("100.01"), "x", ana))
                .isInstanceOf(BusinessException.class);
        cash.addMovement(s.getId(), MovementType.PAID_OUT, new BigDecimal("100.00"), "all to the safe", ana);
        cash.close(s.getId(), BigDecimal.ZERO, null, ana);
        assertThatThrownBy(() -> cash.addMovement(s.getId(), MovementType.PAID_IN, BigDecimal.ONE, "x", ana))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cash.close(s.getId(), BigDecimal.ZERO, null, ana)).isInstanceOf(BusinessException.class);
    }

    @Test
    void onlyTheOwnerOrAManagerOfTheSameBranchCanActOnAShift() {
        RegisterShift s = cash.open(REGISTER_1, new BigDecimal("10.00"), ana);
        assertThatThrownBy(() -> cash.close(s.getId(), BigDecimal.TEN, null, ben)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cash.close(s.getId(), BigDecimal.TEN, null, elsewhere)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cash.get(s.getId(), elsewhere.branchId())).isInstanceOf(BusinessException.class);
        assertThat(cash.close(s.getId(), BigDecimal.TEN, null, boss).getClosedByName()).isEqualTo("Boss");
    }

    @Test
    void requiringAShiftBlocksCashOnlyForCashiersWithoutOne() {
        cash.updateSettings(true, new BigDecimal("5.00"));
        assertThatThrownBy(() -> cashSale("u-ana", "10.00")).isInstanceOf(BusinessException.class);
        cash.open(REGISTER_1, new BigDecimal("0.00"), ana);
        assertThat(cashSale("u-ana", "10.00").getShiftId()).isNotNull();
        // checks are not cash: no shift needed
        UUID saleId = sale("20.00");
        payments.create(saleId, PaymentMethod.CHECK, new BigDecimal("20.00"), null, "5001", "First Bank", "Jo", null,
                "u-ben", "Ben");
    }

    @Test
    void registersAreUniquePerBranchAndCanBeSwitchedOff() {
        var r = cash.createRegister("Front desk", boss);
        assertThatThrownBy(() -> cash.createRegister("front DESK", boss)).isInstanceOf(BusinessException.class);
        cash.updateRegister(r.getId(), null, false, boss);
        assertThatThrownBy(() -> cash.open(r.getId(), BigDecimal.ONE, ana)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> cash.updateRegister(r.getId(), "x", true, elsewhere)).isInstanceOf(BusinessException.class);
    }
}
