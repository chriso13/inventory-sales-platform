package com.isp.credit;

import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditPayment;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.CustomerRef;
import com.isp.credit.domain.PaymentMethod;
import com.isp.credit.domain.PaymentStatus;
import com.isp.credit.gateway.MockCardGateway;
import com.isp.credit.repo.CreditAccountRepository;
import com.isp.credit.repo.CreditTransactionRepository;
import com.isp.credit.service.Actor;
import com.isp.credit.service.CreditAccountService;
import com.isp.credit.service.CreditEvents;
import com.isp.credit.service.CreditPaymentService;
import com.isp.credit.service.CreditPaymentService.Command;
import com.isp.credit.service.CreditPurchaseService;
import com.isp.credit.service.CreditSettingsService;
import com.isp.credit.service.CustomerDirectory;
import com.isp.credit.service.Ledger;
import com.isp.messaging.OutboxService;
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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Credit rules on real PostgreSQL: limits, purchases, repayments, checks, cards, ledger and constraints. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({com.isp.credit.audit.Auditor.class, CreditAccountService.class, CreditPurchaseService.class, CreditPaymentService.class, CreditSettingsService.class,
        CreditEvents.class, Ledger.class, MockCardGateway.class, CreditServiceIT.Config.class})
class CreditServiceIT {

    @TestConfiguration
    static class Config {
        @Bean com.isp.messaging.audit.AuditClient auditClient(OutboxService outbox, org.springframework.transaction.PlatformTransactionManager tm) { return new com.isp.messaging.audit.AuditClient(outbox, tm, "test"); }
        @Bean
        OutboxService outboxService(JdbcTemplate jdbc) { return new OutboxService(jdbc); }

        @Bean
        Clock clock() { return Clock.systemDefaultZone(); }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @MockBean CustomerDirectory customers;

    @Autowired CreditAccountService accounts;
    @Autowired CreditPurchaseService purchases;
    @Autowired CreditPaymentService payments;
    @Autowired CreditAccountRepository accountRepo;
    @Autowired CreditTransactionRepository ledger;
    @Autowired JdbcTemplate jdbc;

    private static final Actor USER = new Actor("u1", "Manager");

    private UUID customer(String name) {
        CustomerRef c = new CustomerRef();
        c.setCustomerId(UUID.randomUUID());
        c.setCustomerNumber("C-" + UUID.randomUUID().toString().substring(0, 6));
        c.setDisplayName(name);
        c.setActive(true);
        when(customers.find(c.getCustomerId())).thenReturn(Optional.of(c));
        jdbc.update("insert into customer_refs (customer_id, customer_number, display_name, active) values (?,?,?,true)",
                c.getCustomerId(), c.getCustomerNumber(), name);
        return c.getCustomerId();
    }

    private CreditAccount account(String limit) {
        return accounts.create(customer("Ana"), new BigDecimal(limit), null, null, USER);
    }

    /** A sale of {@code total} for the customer, charged to credit. */
    private CreditPurchaseService.Outcome charge(CreditAccount a, String total) {
        UUID sale = UUID.randomUUID();
        purchases.openSale(sale, "S-" + sale.toString().substring(0, 6), a.getCustomerId(), new BigDecimal(total), null);
        return purchases.authorize(sale, USER, null);
    }

    private CreditPayment pay(CreditAccount a, PaymentMethod m, String amount) {
        return payments.create(new Command(a.getId(), amount == null ? null : new BigDecimal(amount), amount == null, m,
                m == PaymentMethod.CHECK ? "1001" : null, m == PaymentMethod.CHECK ? "First Bank" : null,
                UUID.randomUUID().toString(), null), USER);
    }

    private CreditAccount fresh(CreditAccount a) { return accountRepo.findById(a.getId()).orElseThrow(); }

    @Test
    void purchaseUsesCreditAndExampleOneHolds() {
        CreditAccount a = account("200.00");
        assertThat(charge(a, "130.00").approved()).isTrue();
        CreditAccount x = fresh(a);
        assertThat(x.getOutstanding()).isEqualByComparingTo("130.00");
        assertThat(x.available()).isEqualByComparingTo("70.00");
        assertThat(x.getTotalCreditUsed()).isEqualByComparingTo("130.00");

        var rejected = charge(x, "100.00");
        assertThat(rejected.approved()).isFalse();
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("130.00");
        assertThat(charge(x, "70.00").approved()).isTrue();
        assertThat(fresh(a).available()).isEqualByComparingTo("0.00");
    }

    @Test
    void aSaleIsNeverChargedTwice() {
        CreditAccount a = account("200.00");
        UUID sale = UUID.randomUUID();
        purchases.openSale(sale, "S-DUP", a.getCustomerId(), new BigDecimal("50.00"), null);
        purchases.authorize(sale, USER, null);
        purchases.authorize(sale, USER, null);                                 // the cashier clicked twice
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("50.00");
    }

    @Test
    void exampleTwoPartialCashPaymentRestoresCredit() {
        CreditAccount a = account("300.00");
        charge(a, "300.00");
        CreditPayment p = pay(a, PaymentMethod.CASH, "140.00");
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getRemainingAfter()).isEqualByComparingTo("160.00");
        CreditAccount x = fresh(a);
        assertThat(x.getOutstanding()).isEqualByComparingTo("160.00");
        assertThat(x.available()).isEqualByComparingTo("140.00");
        assertThat(x.getTotalRepaid()).isEqualByComparingTo("140.00");
    }

    @Test
    void exampleThreeFullPaymentClearsTheDebt() {
        CreditAccount a = account("300.00");
        charge(a, "300.00");
        CreditPayment p = pay(a, PaymentMethod.CASH, null);
        assertThat(p.isFullPayment()).isTrue();
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("0.00");
        assertThat(fresh(a).available()).isEqualByComparingTo("300.00");
    }

    @Test
    void installmentsEndAtZeroAndCannotExceedTheDebt() {
        CreditAccount a = account("300.00");
        charge(a, "300.00");
        String[] pay = {"50.00", "40.00", "60.00", "100.00"};
        String[] left = {"250.00", "210.00", "150.00", "50.00"};
        for (int i = 0; i < pay.length; i++) {
            assertThat(pay(a, PaymentMethod.CASH, pay[i]).getRemainingAfter()).isEqualByComparingTo(left[i]);
        }
        assertThatThrownBy(() -> pay(a, PaymentMethod.CASH, "50.01")).isInstanceOf(BusinessException.class);
        assertThat(pay(a, PaymentMethod.CASH, "50.00").getRemainingAfter()).isEqualByComparingTo("0.00");
        assertThat(fresh(a).available()).isEqualByComparingTo("300.00");
    }

    @Test
    void aCheckCountsOnlyWhenItClearsAndABouncedOneRestoresNothing() {
        CreditAccount a = account("300.00");
        charge(a, "200.00");
        CreditPayment chk = pay(a, PaymentMethod.CHECK, "100.00");
        assertThat(chk.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("200.00");

        payments.bounceCheck(chk.getId(), "No funds", USER);
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("200.00");
        assertThat(fresh(a).available()).isEqualByComparingTo("100.00");

        CreditPayment second = pay(a, PaymentMethod.CHECK, "100.00");
        second = payments.clearCheck(second.getId(), USER);
        assertThat(second.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("100.00");
    }

    @Test
    void aDeclinedCardRestoresNothingAnApprovedOneDoes() {
        CreditAccount a = account("300.00");
        charge(a, "150.00");
        CreditPayment declined = pay(a, PaymentMethod.CREDIT_CARD, "50.00");
        payments.settleCard(declined.getId(), false, "Declined", USER);
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("150.00");

        CreditPayment ok = pay(a, PaymentMethod.CREDIT_CARD, "50.00");
        payments.settleCard(ok.getId(), true, null, USER);
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("100.00");
    }

    @Test
    void theSameIdempotencyKeyDoesNotPayTwice() {
        CreditAccount a = account("300.00");
        charge(a, "100.00");
        Command c = new Command(a.getId(), new BigDecimal("30.00"), false, PaymentMethod.CASH, null, null, "key-1", null);
        CreditPayment first = payments.create(c, USER);
        CreditPayment again = payments.create(c, USER);
        assertThat(again.getId()).isEqualTo(first.getId());
        assertThat(fresh(a).getOutstanding()).isEqualByComparingTo("70.00");
    }

    @Test
    void suspendedAccountsCannotBuyButCanStillPay() {
        CreditAccount a = account("300.00");
        charge(a, "100.00");
        accounts.changeStatus(a.getId(), CreditStatus.SUSPENDED, "Late payments", USER);
        assertThat(charge(a, "10.00").approved()).isFalse();
        pay(a, PaymentMethod.CASH, "10.00");
        accounts.changeStatus(a.getId(), CreditStatus.ACTIVE, null, USER);
        assertThat(charge(a, "10.00").approved()).isTrue();
    }

    @Test
    void theLimitCannotGoBelowWhatIsOwedAndAClosedAccountNeedsAZeroBalance() {
        CreditAccount a = account("300.00");
        charge(a, "200.00");
        assertThatThrownBy(() -> accounts.changeLimit(a.getId(), new BigDecimal("150.00"), null, "Cut", USER))
                .isInstanceOf(BusinessException.class);
        assertThat(accounts.changeLimit(a.getId(), new BigDecimal("500.00"), null, "Raise", USER).getCreditLimit())
                .isEqualByComparingTo("500.00");
        assertThatThrownBy(() -> accounts.changeStatus(a.getId(), CreditStatus.CLOSED, null, USER))
                .isInstanceOf(BusinessException.class);
        pay(a, PaymentMethod.CASH, null);
        assertThat(accounts.changeStatus(a.getId(), CreditStatus.CLOSED, null, USER).getStatus()).isEqualTo(CreditStatus.CLOSED);
    }

    @Test
    void aCustomerHasOneAccountOnly() {
        UUID c = customer("Bob");
        accounts.create(c, new BigDecimal("100.00"), null, null, USER);
        assertThatThrownBy(() -> accounts.create(c, new BigDecimal("100.00"), null, null, USER))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void theLedgerRecordsEveryChangeAndCannotBeEdited() {
        CreditAccount a = account("300.00");
        charge(a, "100.00");
        pay(a, PaymentMethod.CASH, "40.00");
        accounts.changeLimit(a.getId(), new BigDecimal("400.00"), null, "Raise", USER);
        var types = ledger.findAll().stream().filter(t -> t.getAccountId().equals(a.getId()))
                .map(t -> t.getType().name()).toList();
        assertThat(types).contains("ACCOUNT_OPENED", "PURCHASE", "REPAYMENT", "LIMIT_CHANGE");
        assertThatThrownBy(() -> jdbc.update("update credit_transactions set amount = 1 where account_id = ?", a.getId()))
                .hasMessageContaining("append");
    }

    @Test
    void theDatabaseItselfRefusesABalanceAboveTheLimit() {
        CreditAccount a = account("100.00");
        assertThatThrownBy(() -> jdbc.update("update credit_accounts set outstanding = 150 where id = ?", a.getId()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
