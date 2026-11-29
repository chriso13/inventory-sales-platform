package com.isp.credit;

import com.isp.common.web.BusinessException;
import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.domain.PurchaseStatus;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.service.ReceivableService;
import jakarta.persistence.EntityManager;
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
import java.time.LocalDate;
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
        CreditEvents.class, Ledger.class, MockCardGateway.class, ReceivableService.class, ReceivableServiceIT.Config.class})
class ReceivableServiceIT {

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
    @Autowired ReceivableService receivables;
    @Autowired CreditAccountRepository accountRepo;
    @Autowired CreditTransactionRepository ledger;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;

    private static final Actor USER = new Actor("u1", "Manager");
    private static final Actor HQ = new Actor("u-hq", "Head office");

    private CreditAccount account(String name, String limit) {
        CustomerRef c = new CustomerRef();
        c.setCustomerId(UUID.randomUUID());
        c.setCustomerNumber("C-" + UUID.randomUUID().toString().substring(0, 6));
        c.setDisplayName(name);
        c.setActive(true);
        when(customers.find(c.getCustomerId())).thenReturn(Optional.of(c));
        jdbc.update("insert into customer_refs (customer_id, customer_number, display_name, active) values (?,?,?,true)",
                c.getCustomerId(), c.getCustomerNumber(), name);
        return accounts.create(c.getCustomerId(), new BigDecimal(limit), null, null, USER);
    }

    /** A credit purchase of {@code total} due {@code dueInDays} from today (negative = already late). */
    private UUID purchase(CreditAccount a, String total, int dueInDays, UUID branch) {
        UUID sale = UUID.randomUUID();
        purchases.openSale(sale, "S-" + sale.toString().substring(0, 6), a.getCustomerId(), new BigDecimal(total), null);
        assertThat(purchases.authorize(sale, USER, null).approved()).isTrue();
        em.flush();
        jdbc.update("update credit_purchases set due_date = ?, branch_id = ? where sale_id = ?",
                java.sql.Date.valueOf(LocalDate.now().plusDays(dueInDays)), branch, sale);
        em.clear();
        return jdbc.queryForObject("select id from credit_purchases where sale_id = ?", UUID.class, sale);
    }

    private CreditAccount fresh(CreditAccount a) { return accountRepo.findById(a.getId()).orElseThrow(); }

    @Test
    void writeOffClearsAnOverduePurchaseSuspendsTheAccountAndLeavesALedgerLine() {
        CreditAccount a = account("Ana", "500.00");
        UUID late = purchase(a, "120.00", -10, BRANCH_A);
        purchase(a, "80.00", 5, BRANCH_A);                       // not due: stays

        CreditPurchase p = receivables.writeOff(late, "Customer cannot be found", HQ);
        assertThat(p.getStatus()).isEqualTo(PurchaseStatus.WRITTEN_OFF);
        assertThat(p.getWrittenOff()).isEqualByComparingTo("120.00");
        assertThat(p.getRemaining()).isEqualByComparingTo("0");

        CreditAccount x = fresh(a);
        assertThat(x.getOutstanding()).isEqualByComparingTo("80.00");
        assertThat(x.getTotalWrittenOff()).isEqualByComparingTo("120.00");
        assertThat(x.getTotalRepaid()).isEqualByComparingTo("0");           // not a repayment
        assertThat(x.getStatus()).isEqualTo(CreditStatus.SUSPENDED);
        assertThat(ledger.findByAccountIdAndTypeOrderByCreatedAtDescSeqDesc(a.getId(), TransactionType.WRITE_OFF,
                org.springframework.data.domain.PageRequest.of(0, 5)).getContent()).hasSize(1);
    }

    @Test
    void writeOffRefusesWhatIsNotOverdueNotOpenOrWithoutReason() {
        CreditAccount a = account("Ben", "500.00");
        UUID current = purchase(a, "50.00", 3, BRANCH_A);
        UUID late = purchase(a, "60.00", -3, BRANCH_A);

        assertThatThrownBy(() -> receivables.writeOff(current, "x", HQ)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> receivables.writeOff(late, "  ", HQ)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> receivables.writeOff(UUID.randomUUID(), "x", HQ)).isInstanceOf(BusinessException.class);

        receivables.writeOff(late, "uncollectable", HQ);
        assertThatThrownBy(() -> receivables.writeOff(late, "again", HQ)).isInstanceOf(BusinessException.class);
    }

    @Test
    void agingGroupsByDaysLateByCustomerAndFiltersByBranch() {
        CreditAccount a = account("Cora", "5000.00");
        CreditAccount b = account("Dan", "5000.00");
        purchase(a, "100.00", 10, BRANCH_A);                     // not due
        purchase(a, "200.00", -5, BRANCH_A);                     // 1-30
        purchase(a, "300.00", -45, BRANCH_B);                    // 31-60, other branch
        purchase(b, "400.00", -75, BRANCH_A);                    // 61-90
        purchase(b, "500.00", -120, BRANCH_A);                   // over 90

        var all = receivables.aging(null, LocalDate.now());
        assertThat(all.allBranches()).isTrue();
        assertThat(all.totals().notDue()).isEqualByComparingTo("100.00");
        assertThat(all.totals().days1to30()).isEqualByComparingTo("200.00");
        assertThat(all.totals().days31to60()).isEqualByComparingTo("300.00");
        assertThat(all.totals().days61to90()).isEqualByComparingTo("400.00");
        assertThat(all.totals().over90()).isEqualByComparingTo("500.00");
        assertThat(all.totals().total()).isEqualByComparingTo("1500.00");
        assertThat(all.customers().stream().filter(r -> r.customerName().equals("Dan")).findFirst().orElseThrow()
                .total()).isEqualByComparingTo("900.00");

        var onlyA = receivables.aging(BRANCH_A, LocalDate.now());
        assertThat(onlyA.allBranches()).isFalse();
        assertThat(onlyA.totals().total()).isEqualByComparingTo("1200.00");   // branch B's 300 is not in it
        assertThat(onlyA.totals().days31to60()).isEqualByComparingTo("0");
    }

    @Test
    void bucketBoundaries() {
        assertThat(ReceivableService.bucket(-3)).isZero();
        assertThat(ReceivableService.bucket(0)).isZero();
        assertThat(ReceivableService.bucket(1)).isEqualTo(1);
        assertThat(ReceivableService.bucket(30)).isEqualTo(1);
        assertThat(ReceivableService.bucket(31)).isEqualTo(2);
        assertThat(ReceivableService.bucket(60)).isEqualTo(2);
        assertThat(ReceivableService.bucket(61)).isEqualTo(3);
        assertThat(ReceivableService.bucket(90)).isEqualTo(3);
        assertThat(ReceivableService.bucket(91)).isEqualTo(4);
    }

    private static final UUID BRANCH_A = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID BRANCH_B = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
}
