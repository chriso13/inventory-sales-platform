package com.isp.payment;

import com.isp.common.web.BusinessException;
import com.isp.payment.domain.Payment;
import com.isp.payment.domain.PaymentMethod;
import com.isp.payment.domain.PaymentStatus;
import com.isp.payment.gateway.MockCardGateway;
import com.isp.payment.repo.PaymentRepository;
import com.isp.payment.service.PaymentService;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Payment rules on real PostgreSQL: all four methods, split payments, checks, overpayment, refunds. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.payment.audit.Auditor.class, PaymentService.class, MockCardGateway.class, PaymentServiceIT.Config.class})
class PaymentServiceIT {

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

    @Autowired PaymentService service;
    @Autowired PaymentRepository payments;
    @Autowired MockCardGateway gateway;
    @Autowired JdbcTemplate jdbc;

    private UUID openSale(String total) {
        UUID saleId = UUID.randomUUID();
        service.openAccount(saleId, "S-T-" + saleId.toString().substring(0, 6), null, new BigDecimal(total), null);
        return saleId;
    }

    private Payment pay(UUID saleId, PaymentMethod m, String amount) {
        return service.create(saleId, m, new BigDecimal(amount), null, null, null, null, null, "u1", "Cashier")
                .payment();
    }

    private Payment check(UUID saleId, String amount, String number) {
        return service.create(saleId, PaymentMethod.CHECK, new BigDecimal(amount), null, number, "First Bank",
                "Jane Doe", null, "u1", "Cashier").payment();
    }

    private long events(UUID saleId, String type) {
        return jdbc.queryForObject("select count(*) from outbox_events where event_type = ? and event_key = ?",
                Long.class, type, saleId.toString());
    }

    @Test
    void cashPaymentCompletesTheSaleAndComputesChange() {
        UUID sale = openSale("20.00");
        Payment p = service.create(sale, PaymentMethod.CASH, new BigDecimal("20.00"), new BigDecimal("50.00"),
                null, null, null, null, "u1", "Cashier").payment();

        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getCashChange()).isEqualByComparingTo("30.00");
        assertThat(events(sale, "PaymentCompleted")).isEqualTo(1);
    }

    @Test
    void cashTenderedBelowTheAmountIsRejected() {
        UUID sale = openSale("20.00");
        assertThatThrownBy(() -> service.create(sale, PaymentMethod.CASH, new BigDecimal("20.00"),
                new BigDecimal("10.00"), null, null, null, null, "u1", "C"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void creditCardStaysPendingUntilTheProcessorConfirms() {
        UUID sale = openSale("30.00");
        var result = service.create(sale, PaymentMethod.CREDIT_CARD, new BigDecimal("30.00"), null, null, null, null,
                null, "u1", "C");
        assertThat(result.clientSecret()).isNotBlank();
        assertThat(result.payment().getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(events(sale, "PaymentCompleted")).isZero();

        gateway.setResult(result.payment().getCardIntentId(), true, "credit");
        Payment done = service.syncCard(result.payment().getId());

        assertThat(done.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(done.getMethod()).isEqualTo(PaymentMethod.CREDIT_CARD);
        assertThat(events(sale, "PaymentCompleted")).isEqualTo(1);
    }

    @Test
    void debitCardIsRecordedAsDebitWhenTheProcessorSaysSo() {
        UUID sale = openSale("12.00");
        var result = service.create(sale, PaymentMethod.DEBIT_CARD, new BigDecimal("12.00"), null, null, null, null,
                null, "u1", "C");
        gateway.setResult(result.payment().getCardIntentId(), true, "debit");

        Payment done = service.syncCard(result.payment().getId());

        assertThat(done.getMethod()).isEqualTo(PaymentMethod.DEBIT_CARD);
        assertThat(done.getCardFunding()).isEqualTo("debit");
    }

    @Test
    void cashierPickingCreditForADebitCardIsCorrectedFromTheProcessorData() {
        UUID sale = openSale("12.00");
        var result = service.create(sale, PaymentMethod.CREDIT_CARD, new BigDecimal("12.00"), null, null, null, null,
                null, "u1", "C");
        gateway.setResult(result.payment().getCardIntentId(), true, "debit");

        assertThat(service.syncCard(result.payment().getId()).getMethod()).isEqualTo(PaymentMethod.DEBIT_CARD);
    }

    @Test
    void declinedCardStaysPendingWithTheReasonAndCanBeCancelled() {
        UUID sale = openSale("30.00");
        Payment p = service.create(sale, PaymentMethod.CREDIT_CARD, new BigDecimal("30.00"), null, null, null, null,
                null, "u1", "C").payment();
        gateway.setResult(p.getCardIntentId(), false, null);

        Payment after = service.syncCard(p.getId());
        assertThat(after.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(after.getFailureReason()).contains("declined");

        assertThat(service.cancel(p.getId()).getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        // the balance is free again
        assertThat(service.accountView(sale).remaining()).isEqualByComparingTo("30.00");
    }

    @Test
    void splitPaymentCompletesOnlyWhenTheTotalIsCovered() {
        UUID sale = openSale("100.00");
        pay(sale, PaymentMethod.CASH, "40.00");
        assertThat(events(sale, "PaymentCompleted")).isZero();

        var card = service.create(sale, PaymentMethod.DEBIT_CARD, new BigDecimal("60.00"), null, null, null, null,
                null, "u1", "C").payment();
        gateway.setResult(card.getCardIntentId(), true, "debit");
        service.syncCard(card.getId());

        assertThat(events(sale, "PaymentCompleted")).isEqualTo(1);
        assertThat(service.accountView(sale).remaining()).isEqualByComparingTo("0.00");
    }

    @Test
    void overpaymentIsRejected() {
        UUID sale = openSale("50.00");
        pay(sale, PaymentMethod.CASH, "30.00");
        assertThatThrownBy(() -> pay(sale, PaymentMethod.CASH, "25.00")).isInstanceOf(BusinessException.class);
    }

    @Test
    void pendingCardAmountReservesPartOfTheBalance() {
        UUID sale = openSale("50.00");
        pay(sale, PaymentMethod.CREDIT_CARD, "40.00");
        assertThatThrownBy(() -> pay(sale, PaymentMethod.CASH, "20.00")).isInstanceOf(BusinessException.class);
        pay(sale, PaymentMethod.CASH, "10.00");
    }

    @Test
    void checkMovesTheSaleToAwaitingClearanceThenCompletesWhenCleared() {
        UUID sale = openSale("80.00");
        Payment c = check(sale, "80.00", "1001");

        assertThat(c.getStatus()).isEqualTo(PaymentStatus.AWAITING_CLEARANCE);
        assertThat(events(sale, "PaymentAwaitingClearance")).isEqualTo(1);
        assertThat(events(sale, "PaymentCompleted")).isZero();

        service.clearCheck(c.getId());
        assertThat(events(sale, "PaymentCompleted")).isEqualTo(1);
        assertThat(events(sale, "PaymentAwaitingClearance")).isEqualTo(1);     // still only once
    }

    @Test
    void cashPlusCheckSplitWaitsForTheCheck() {
        UUID sale = openSale("100.00");
        pay(sale, PaymentMethod.CASH, "30.00");
        Payment c = check(sale, "70.00", "2002");

        assertThat(events(sale, "PaymentAwaitingClearance")).isEqualTo(1);
        service.clearCheck(c.getId());
        assertThat(events(sale, "PaymentCompleted")).isEqualTo(1);
    }

    @Test
    void bouncedCheckFreesTheBalanceForAnotherPayment() {
        UUID sale = openSale("80.00");
        Payment c = check(sale, "80.00", "3003");

        service.bounceCheck(c.getId(), "Insufficient funds");
        assertThat(service.accountView(sale).remaining()).isEqualByComparingTo("80.00");

        pay(sale, PaymentMethod.CASH, "80.00");
        assertThat(events(sale, "PaymentCompleted")).isEqualTo(1);
    }

    @Test
    void theSameCheckCannotBeTakenTwice() {
        UUID sale = openSale("100.00");
        check(sale, "40.00", "4004");
        assertThatThrownBy(() -> check(sale, "40.00", "4004")).isInstanceOf(BusinessException.class);
    }

    @Test
    void retriedRequestWithTheSameIdempotencyKeyReturnsTheSamePayment() {
        UUID sale = openSale("50.00");
        var first = service.create(sale, PaymentMethod.CASH, new BigDecimal("50.00"), null, null, null, null, "key-1",
                "u1", "C").payment();
        var second = service.create(sale, PaymentMethod.CASH, new BigDecimal("50.00"), null, null, null, null, "key-1",
                "u1", "C").payment();
        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(payments.findBySaleIdOrderByCreatedAt(sale)).hasSize(1);
    }

    @Test
    void partialAndFullRefundsUpdateTheStatusAndCannotExceedThePayment() {
        UUID sale = openSale("50.00");
        Payment p = pay(sale, PaymentMethod.CASH, "50.00");

        service.refund(p.getId(), new BigDecimal("20.00"), "Damaged", "u1");
        assertThat(service.get(p.getId()).getStatus()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);

        assertThatThrownBy(() -> service.refund(p.getId(), new BigDecimal("40.00"), "Too much", "u1"))
                .isInstanceOf(BusinessException.class);

        service.refund(p.getId(), new BigDecimal("30.00"), "Rest", "u1");
        assertThat(service.get(p.getId()).getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void cardRefundGoesThroughTheProcessor() {
        UUID sale = openSale("25.00");
        var card = service.create(sale, PaymentMethod.CREDIT_CARD, new BigDecimal("25.00"), null, null, null, null,
                null, "u1", "C").payment();
        gateway.setResult(card.getCardIntentId(), true, "credit");
        service.syncCard(card.getId());

        var refund = service.refund(card.getId(), new BigDecimal("10.00"), "Return", "u1");
        assertThat(refund.getGatewayRefundId()).startsWith("re_mock_");
    }

    @Test
    void returnRefundIsSplitMostRecentPaymentFirstAndConfirmed() {
        UUID sale = openSale("100.00");
        Payment cash = pay(sale, PaymentMethod.CASH, "60.00");
        Payment card = service.create(sale, PaymentMethod.CREDIT_CARD, new BigDecimal("40.00"), null, null, null,
                null, null, "u1", "C").payment();
        gateway.setResult(card.getCardIntentId(), true, "credit");
        service.syncCard(card.getId());

        UUID returnId = UUID.randomUUID();
        service.refundForReturn(sale, returnId, new BigDecimal("55.00"), "Return");
        service.refundForReturn(sale, returnId, new BigDecimal("55.00"), "Return");     // duplicate command

        assertThat(service.get(card.getId()).getRefundedAmount()).isEqualByComparingTo("40.00");
        assertThat(service.get(cash.getId()).getRefundedAmount()).isEqualByComparingTo("15.00");
        assertThat(events(sale, "RefundCompleted")).isEqualTo(1);
    }

    @Test
    void returnRefundLargerThanWhatWasPaidFailsCleanly() {
        UUID sale = openSale("30.00");
        pay(sale, PaymentMethod.CASH, "30.00");

        UUID returnId = UUID.randomUUID();
        service.refundForReturn(sale, returnId, new BigDecimal("45.00"), "Return");

        assertThat(events(sale, "RefundFailed")).isEqualTo(1);
        assertThat(events(sale, "RefundCompleted")).isZero();
    }

    @Test
    void cancellingTheSaleReturnsPartialPaymentsAndStopsPendingCards() {
        UUID sale = openSale("100.00");
        Payment cash = pay(sale, PaymentMethod.CASH, "30.00");
        Payment card = pay(sale, PaymentMethod.CREDIT_CARD, "70.00");

        service.closeAccount(sale, "Sale cancelled");

        assertThat(service.get(cash.getId()).getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(service.get(card.getId()).getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThatThrownBy(() -> pay(sale, PaymentMethod.CASH, "10.00")).isInstanceOf(BusinessException.class);
    }
}
